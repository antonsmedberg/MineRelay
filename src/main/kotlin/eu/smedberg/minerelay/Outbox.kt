package eu.smedberg.minerelay

import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicBoolean

enum class Enqueued { SAVED, DUPLICATE, CONFLICT, QUARANTINED, FULL }

internal data class Pending(val id: Long, val frame: Frame)
data class Depth(val pending: Int, val quarantined: Int)

/** Share one instance per queue. Each write commits before the next network call. */
class Outbox private constructor(private val db: Connection, private val capacity: Int) : AutoCloseable {
    private val draining = AtomicBoolean()

    internal fun <T> singleConsumer(block: () -> T): T {
        check(draining.compareAndSet(false, true)) { "Another delivery pass is running" }
        return try {
            block()
        } finally {
            draining.set(false)
        }
    }

    init {
        db.createStatement().use { statement ->
            statement.executeUpdate(
                """
                CREATE TABLE IF NOT EXISTS outbox (
                    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                    asset BIGINT NOT NULL,
                    seq_no BIGINT NOT NULL,
                    frame BINARY(${Frame.SIZE}) NOT NULL,
                    rejected BOOLEAN NOT NULL DEFAULT FALSE,
                    UNIQUE(asset, seq_no)
                )
                """.trimIndent(),
            )
        }
    }

    @Synchronized
    fun enqueue(frame: Frame): Enqueued {
        val bytes = frame.encode()
        existingStatus(frame, bytes)?.let { return it }
        if (isFull()) return Enqueued.FULL
        db.prepareStatement("INSERT INTO outbox (asset, seq_no, frame) VALUES (?, ?, ?)").use {
            it.setLong(1, frame.asset)
            it.setLong(2, frame.sequence)
            it.setBytes(3, bytes)
            check(it.executeUpdate() == 1)
        }
        return Enqueued.SAVED
    }

    private fun existingStatus(frame: Frame, bytes: ByteArray): Enqueued? {
        val lookup = "SELECT frame, rejected FROM outbox WHERE asset = ? AND seq_no = ?"
        db.prepareStatement(lookup).use { query ->
            query.setLong(1, frame.asset)
            query.setLong(2, frame.sequence)
            query.executeQuery().use { row ->
                return when {
                    !row.next() -> null
                    !bytes.contentEquals(row.getBytes("frame")) -> Enqueued.CONFLICT
                    row.getBoolean("rejected") -> Enqueued.QUARANTINED
                    else -> Enqueued.DUPLICATE
                }
            }
        }
    }

    private fun isFull(): Boolean = db.createStatement().use { statement ->
        statement.executeQuery("SELECT COUNT(*) FROM outbox").use { rows ->
            check(rows.next())
            rows.getInt(1) >= capacity
        }
    }

    @Synchronized
    fun depth(): Depth = db.createStatement().use { statement ->
        val sql = "SELECT COUNT(*) FILTER (WHERE NOT rejected), COUNT(*) FILTER (WHERE rejected) FROM outbox"
        statement.executeQuery(sql).use {
            check(it.next())
            Depth(it.getInt(1), it.getInt(2))
        }
    }

    @Synchronized
    fun quarantined(): List<Frame> = db.createStatement().use { statement ->
        statement.executeQuery("SELECT frame FROM outbox WHERE rejected ORDER BY id").use { rows ->
            buildList {
                while (rows.next()) add(Frame.decode(rows.getBytes(1)))
            }
        }
    }

    @Synchronized
    internal fun next(): Pending? = db.createStatement().use { statement ->
        val sql = "SELECT id, frame FROM outbox WHERE NOT rejected ORDER BY id FETCH FIRST ROW ONLY"
        statement.executeQuery(sql).use { rows ->
            if (rows.next()) Pending(rows.getLong(1), Frame.decode(rows.getBytes(2))) else null
        }
    }

    @Synchronized
    internal fun complete(id: Long, quarantine: Boolean) {
        val sql = if (quarantine) "UPDATE outbox SET rejected = TRUE WHERE id = ?" else "DELETE FROM outbox WHERE id = ?"
        db.prepareStatement(sql).use {
            it.setLong(1, id)
            check(it.executeUpdate() == 1)
        }
    }

    override fun close() = db.close()

    companion object {
        fun open(capacity: Int = 10_000): Outbox =
            connect("jdbc:h2:file:./data/outbox;WRITE_DELAY=0", capacity)

        internal fun connect(url: String, capacity: Int): Outbox {
            require(capacity > 0)
            val connection = DriverManager.getConnection(url, "sa", "")
            try {
                return Outbox(connection, capacity)
            } catch (failure: Exception) {
                connection.close()
                throw failure
            }
        }
    }
}
