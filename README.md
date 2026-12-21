# MineRelay

[![Verify](https://github.com/antonsmedberg/MineRelay/actions/workflows/verify.yml/badge.svg)](https://github.com/antonsmedberg/MineRelay/actions/workflows/verify.yml)

I wrote MineRelay in Kotlin to keep sensor readings on disk during network outages. My example is a conveyor in an underground mine. A small [C program](node/sample.c) simulates the bearing sensor, so you can try it on a laptop.

The part I wanted to get right was **when to delete a reading**. If the connection drops after the server saves it, the gateway has no way to tell what happened. I keep the reading until [SensorLedger](https://github.com/antonsmedberg/SensorLedger) confirms it has the same data.

## Try it offline

From this checkout, run these commands with JDK 25, Bash and a C17 compiler that supports UBSan, such as Clang or GCC.

```sh
./mvnw clean verify
./scripts/check-node.sh
```

The script feeds the same 28-byte sample to two separate runs of the gateway. A fresh process then checks the queue.

```text
SAVED
DUPLICATE
1 pending, 0 quarantined
```

The sample survived a restart and took up just one row. The script uses a temporary database and leaves the sample in `target/example.frame`.

## How the queue works

I use a local H2 file so the gateway can start without a database server. Each reading has an asset ID and a sample number. I use that pair to spot retries, then compare the bytes to catch two different readings with the same number.

If the network drops halfway through a batch, the gateway keeps the first unconfirmed reading and everything after it. [This test](src/test/kotlin/eu/smedberg/minerelay/OutboxTest.kt) sends samples 7, 8 and 9, interrupts delivery at 8 and checks that only 8 and 9 go out on the next attempt.

[Queue code](src/main/kotlin/eu/smedberg/minerelay/Outbox.kt) · [Frame format and CLI](docs/design.md) · [Run the outage demo with the Java API](https://github.com/antonsmedberg/SensorLedger#run-the-system)
