# Thread Dump Doctor

Zero-dependency **Java 17** JVM thread dump analyzer (`jstack`, `jcmd Thread.print`, `kill -3`) with a light-first diagnostic workbench. Drop real production `.tdump`, `.txt`, or `.log` files directly into memory to detect circular monitor deadlocks, rank lock-contention hotspots, group thread-pool saturation, cluster identical stack traces, and export Markdown RCA briefs or JSON telemetry.

**Live Demo**: [https://thread-dump-doctor-demo.easyflowtech.com](https://thread-dump-doctor-demo.easyflowtech.com)

## Core Capabilities

- **User-First Real File Analysis**: Drag-and-drop local `.txt`, `.tdump`, `.log`, or `.out` thread dumps (up to 10 MB, processed statelessly in RAM via `multipart/form-data`) or paste raw output directly.
- **Wait-For Graph Deadlock Cycle Detection**: Builds a directed thread-to-lock-owner graph and runs DFS cycle detection to surface 2-way and N-way circular monitor deadlocks.
- **Lock-Contention Hotspot Ranking**: Aggregates monitor addresses (`<0x...>`), owning thread state, top owner frame, and blocked waiter counts to pinpoint the exact bottleneck lock.
- **Thread-Pool Saturation & Stack Clustering**: Normalizes worker pool prefixes (`http-nio-8080-exec-*`, `HikariPool-*`, `kafka-consumer-*`) and groups identical top-5 stack signatures.
- **Production Incident Heuristics**: Automatically flags `DEADLOCK_CYCLE`, `LOCK_CONTENTION_STORM`, `DB_POOL_EXHAUSTION` (HikariCP), `DOWNSTREAM_IO_STALL` (socket reads), and `POOL_SATURATION`.
- **Actionable Exports**: Copy or download structured **Markdown RCA Briefs (`.md`)** and **JSON Telemetry (`.json`)** ready for Slack, Jira, or post-mortems.

## Tech Stack

- **Backend**: Java 17 (`com.sun.net.httpserver.HttpServer`, JDK 17 standard library only, zero external JARs)
- **Frontend**: Vanilla HTML5, CSS3 (light-first architectural grid), ES Modules
- **Container**: Multi-stage `eclipse-temurin:17-jdk-alpine` -> `eclipse-temurin:17-jre-alpine`
- **Storage**: Stateless in-memory analysis (`storageMode: "stateless-memory"`, no database required)

## Quick Start (Local)

```bash
cp .env.example .env
make test
make run
```

Open `http://localhost:8080` in your browser.

### Manual `javac` / `java` Commands

```bash
mkdir -p build/classes
javac -d build/classes src/com/yhprojects/threaddump/*.java
PORT=8080 WEB_DIR=web java -cp build/classes com.yhprojects.threaddump.Main
```

## HTTP API

- `GET /api/health` - Returns runtime status, Java version, and `storageMode: "stateless-memory"`.
- `GET /api/presets` - Returns 3 realistic JVM thread dump scenarios (Deadlock + Lock Storm, HikariCP Pool Exhaustion, Healthy Spring Boot Baseline).
- `POST /api/analyze` - Accepts `multipart/form-data` (`file`), `application/json` (`{ "dump": "...", "sourceName": "..." }`), or `text/plain`.

## Docker & Production Deployment

```bash
docker build -t thread-dump-doctor .
docker run -p 8080:8080 -e PORT=8080 -e WEB_DIR=/app/web thread-dump-doctor
```

Or pull the prebuilt image from GitHub Container Registry:

```bash
docker pull ghcr.io/yhprojects02/thread-dump-doctor:latest
docker run -p 8080:8080 ghcr.io/yhprojects02/thread-dump-doctor:latest
```
