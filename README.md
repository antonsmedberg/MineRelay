# MineRelay

[![Verify](https://github.com/antonsmedberg/MineRelay/actions/workflows/verify.yml/badge.svg)](https://github.com/antonsmedberg/MineRelay/actions/workflows/verify.yml)

**Kotlin gateway for underground equipment telemetry** · Kotlin 2.5 · C17 · JVM 25 · H2

A conveyor bearing reports its temperature and vibration while the uplink is down. MineRelay validates the sensor frame, saves it locally and forwards it when the connection returns. If the server commits a reading but the acknowledgement never arrives, the gateway can safely send the same frame again.

```mermaid
flowchart LR
    A["C sensor"] -->|"28 bytes"| B["Kotlin decoder"]
    B --> C[("Disk queue")]
    C -->|"PUT"| D["SensorLedger"]
    D -->|"201 or 204"| E["Remove from queue"]
    D -->|"Conflict"| F["Keep for review"]
```

[Sensor encoder](node/frame.c) · [Kotlin API](src/main/kotlin/eu/smedberg/minerelay) · [Protocol and design](docs/design.md) · [Java backend](https://github.com/antonsmedberg/SensorLedger)

## Try a disconnected gateway

Use JDK 25, Bash and a C17 compiler with UBSan support on macOS or Linux. The Maven wrapper downloads the build tools. Run from the repository root.

```sh
./mvnw clean verify
./scripts/check-node.sh
jar=target/minerelay-1.0.0-cli.jar
java -jar "$jar" enqueue < target/example.frame
java -jar "$jar" status
```

Expect `SAVED` and `Depth(pending=1, quarantined=0)` on a fresh queue. Repeat the enqueue command to see `DUPLICATE`. Each command opens the same file-backed queue in `./data`.

To see reconnection, replay and a server restart in an isolated sandbox, run the [two-project demo](https://github.com/antonsmedberg/SensorLedger#run-the-system). For a running local backend, set the same `LEDGER_INGEST_TOKEN` in the gateway process and run `java -jar "$jar" flush`. The default origin is `http://127.0.0.1:8080`. Remote origins require HTTPS.

## Use the library

```kotlin
val frame = Frame.decode(bytes)
Outbox.open().use { outbox ->
    val result = outbox.enqueue(frame)
    check(result == Enqueued.SAVED || result == Enqueued.DUPLICATE)
}
```

The [tests](src/test/kotlin/eu/smedberg/minerelay) exercise queue capacity, recovery after a failed send, redirects, 2,000 seeded round trips and every single-bit change in the reference frame. GitHub Actions checks JDKs 25 and 27, compiles the C encoder with strict warnings and runs its tests with undefined behavior checks. Successful builds on main deliver a runnable JAR and SHA-256 checksum as a workflow artifact.

This independent portfolio project uses simulated readings. The C encoder runs on the host. A physical sensor bus, industrial gateway and underground radio link remain untested. The example has no machine control path.
