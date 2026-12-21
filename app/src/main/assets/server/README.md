# PocketDrive Self-Hosted Server

A lightweight, high-performance, Google Drive-compatible storage server engineered for **Linux ARM64 (`arm64` / `aarch64`)** and **Linux x64 (`amd64` / `x86_64`)** devices (Raspberry Pi 4/5, Oracle Cloud Ampere, Home NAS, or x86_64 VPS).

## Backend Language & Performance Architecture

- **Runtime & Language**: **Node.js 24 LTS (ESM JavaScript on V8 + C++ libuv)**
- **Embedded Database Engine**: Built-in **`node:sqlite` (`DatabaseSync`, C library)** configured with **Write-Ahead Logging (`WAL`)**, `synchronous = NORMAL`, `temp_store = MEMORY`, a 16 MB page cache, `5s` busy timeout, and cached prepared statements.
- **Zero Native Compilation**: Unlike third-party SQLite npm packages that require compiling C++ via `node-gyp` per CPU architecture, `node:sqlite` ships compiled inside Node itself—so deployment is identical on both **ARM64** and **x64** Linux.
- **Streaming I/O**: Async file uploads/downloads use `128 KB` buffered read streams with HTTP Byte-Range (`RFC 9110`) seeking, ETag caching, gzip JSON compression, and clean stream teardown on aborted mobile connections.

---

## Option 1: Docker Compose (Linux ARM64 & x64)

Docker automatically selects the matching `linux/arm64` or `linux/amd64` Node 24 Alpine base image:

```bash
cp .env.example .env
docker compose up -d
```

To build/push a multi-architecture image explicitly:

```bash
docker buildx build --platform linux/amd64,linux/arm64 -t pocketdrive-server:latest .
```

Open `http://<your-server-ip>:8443` in your browser to claim the admin account and scan the **QR Quick-Connect** code from PocketDrive Android.

---

## Option 2: Bare-Metal Linux (`systemd` on ARM64 / x64)

Requires **Node.js >= 22.13** (Node **24 LTS** recommended — available from [NodeSource](https://deb.nodesource.com/) on Ubuntu, Debian, and Raspberry Pi OS 64-bit).

```bash
# Quick test run
npm install --omit=dev
npm start
```

### Install as a `systemd` Service

```bash
sudo useradd -r -s /usr/sbin/nologin pocketdrive || true
sudo mkdir -p /opt/pocketdrive /var/lib/pocketdrive
sudo cp -r server.js package.json .env.example pocketdrive.service /opt/pocketdrive/
sudo cp /opt/pocketdrive/.env.example /opt/pocketdrive/.env
cd /opt/pocketdrive && sudo npm install --omit=dev
sudo chown -R pocketdrive:pocketdrive /opt/pocketdrive /var/lib/pocketdrive
sudo cp /opt/pocketdrive/pocketdrive.service /etc/systemd/system/pocketdrive.service
sudo systemctl daemon-reload
sudo systemctl enable --now pocketdrive
sudo systemctl status pocketdrive
```

On `SIGTERM` / `SIGINT`, the server cleanly closes HTTP connections and runs `PRAGMA wal_checkpoint(TRUNCATE)` before exiting.
