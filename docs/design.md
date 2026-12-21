# MineRelay on disk and on the wire

## Run the gateway by hand

Build the example with the [offline check](../README.md#try-it-offline) first. These commands create a queue in `./data`. Run them from the same directory each time.

```sh
jar=target/minerelay-1.0.0-cli.jar
java -jar "$jar" enqueue < target/example.frame
java -jar "$jar" status
java -jar "$jar" quarantine
```

To send pending readings, start [SensorLedger](https://github.com/antonsmedberg/SensorLedger/blob/main/docs/design.md#run-locally) and provide the gateway with the same `LEDGER_INGEST_TOKEN`. The gateway needs only the write key.

```sh
java -jar "$jar" flush
```

A flush sends up to 100 readings. Run it again for the next batch or after an outage. There is no background retry loop. The default destination is `http://127.0.0.1:8080`. Set `LEDGER_ORIGIN` to an HTTPS origin for a remote server. [The HTTP client](../src/main/kotlin/eu/smedberg/minerelay/Ledger.kt) refuses redirects.

## What stays on disk

Use one [Outbox](../src/main/kotlin/eu/smedberg/minerelay/Outbox.kt) instance per database. The CLI opens it for one command at a time. H2 commits each change before the next request. The row ID preserves arrival order even if the sensor clock moves backwards.

| Event | Queue behaviour |
| --- | --- |
| New sample | Save the frame and report `SAVED`. |
| Same key and bytes | Report `DUPLICATE` while pending or `QUARANTINED` if it already needs review. |
| Same key, different bytes | Report `CONFLICT` and preserve the original. The caller still owns the new bytes. |
| Queue reaches 10,000 rows | Return `FULL` for new keys. Quarantined rows count towards the limit. |
| HTTP 201 or 204 | Delete the confirmed row. |
| HTTP 400, 409 or 422 | Keep the rejected sample for review and continue with the next row. |
| Connection failure, 408, 429 or 5xx | Stop and keep the current row for the next attempt. |
| Other response | Stop and check the destination, credentials or API version. |

The CLI exits with 0 for success, 1 for a refused enqueue or an incomplete flush, 2 for invalid input or configuration and 3 for a database error. A flush with quarantined rows still exits with 1. The `quarantine` command lists them without changing them.

## Frame v1

Every frame is 28 bytes. The encoder writes each integer in big-endian order so the result is independent of the C compiler’s struct layout.

| Offset | Bytes | Meaning |
| ---: | ---: | --- |
| 0 | 2 | Magic `4d 52` |
| 2 | 1 | Version `01` |
| 3 | 1 | Reserved, must be zero |
| 4 | 4 | Unsigned asset ID, 1 to 4,294,967,295 |
| 8 | 4 | Unsigned sequence, starting at zero |
| 12 | 8 | Unix milliseconds, 0 to 253402300799999 |
| 20 | 2 | Signed temperature in hundredths of °C |
| 22 | 2 | Unsigned vibration velocity in µm/s |
| 24 | 4 | CRC-32C over bytes 0 through 23 |

```text
4d520100 0000002a 00000007 000001a298790e00 fb1e 0c30 a4c0bcdd
```

The [C encoder](../node/frame.c) and [Kotlin decoder](../src/main/kotlin/eu/smedberg/minerelay/Frame.kt) use this reference sample. It represents conveyor 42, reading 7, at 12:00 UTC on 21 December 2026. Its temperature is −12.50 °C and its vibration velocity is 3.120 mm/s.

## Limits

CRC-32C catches accidental corruption. The gateway assumes a trusted sensor and a persistent sequence counter per asset. Replacing a controller or wrapping its counter requires a new identity if the sequence cannot be preserved.

I tested the C code on a host computer. A hardware trial would also need power-loss tests, protected storage, device credentials and a recovery procedure for quarantined readings. The file is unencrypted and the sample controls no machinery.
