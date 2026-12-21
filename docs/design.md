# From the bearing to the outbox

The [C encoder](../node/frame.c) writes integer fields at explicit offsets into a caller-owned buffer. The [JVM decoder](../src/main/kotlin/eu/smedberg/minerelay/Frame.kt) checks the length, version, flags, CRC and field ranges before a frame can enter the queue.

## Frame v1

The example uses big-endian integers and a fixed size of 28 bytes. The sampling node owns a persistent sequence per asset.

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

Asset 42, sample 7, 21 December 2026 at 12:00 UTC. The temperature is −12.50 °C and the vibration velocity is 3.120 mm/s. CRC detects accidental damage. A trusted sensor input is assumed. The checksum supplies no device identity or proof of origin.

## Failure handling

[Outbox](../src/main/kotlin/eu/smedberg/minerelay/Outbox.kt) stores immutable frame bytes in H2 with synchronous writes. One process owns the working directory. One consumer drains the queue while producers can keep enqueueing. An increasing local row ID preserves arrival order even if the device clock drifts.

| Event | Decision |
| --- | --- |
| A second sample has the same asset and sequence | Compare every byte. Keep the original and return `DUPLICATE` or `CONFLICT`. |
| Queue reaches 10,000 rows | Return `FULL` to the producer. Retained conflicts count toward capacity. |
| Server returns 201 or 204 | Delete that local row only after acknowledgement. |
| Server returns 400, 409 or 422 | Quarantine the frame and move on. Run `quarantine` for read-only inspection. |
| Timeout, connection loss, 408, 429 or 5xx | Preserve pending data, stop the batch and return a nonzero exit code. |
| Unexpected response, redirect or permission error | Preserve the row and signal a configuration problem. |

[Relay](../src/main/kotlin/eu/smedberg/minerelay/Relay.kt) sends up to 100 frames per CLI run. A supervisor must schedule retries with backoff and jitter. The process does not own a background timer. Exit 0 means the queue drained, 1 means outstanding work or conflict, 2 indicates invalid input and 3 indicates a storage error.

## Operational boundaries

Use a private working directory and restrict the service account to that directory. The local database is unencrypted. Use a separate identity per deployment and never give the gateway a read token. A field deployment would need per-device provisioning, key rotation, disk alarms, a reviewed quarantine recovery procedure, and hardware power-loss tests. Provision a new identity before sequence wrap or replacement of a controller that cannot preserve its sequence.

If the process stops after the server commits and before local deletion, the same sample is sent on the next pass. [SensorLedger](https://github.com/antonsmedberg/SensorLedger) uses a unique database key to make that retry safe.
