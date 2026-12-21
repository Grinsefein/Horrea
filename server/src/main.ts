import os from 'node:os';
import { app } from './app.ts';
import { config } from './config.ts';
import { db } from './db/database.ts';
import { cleanupStaleTempAndCodes, purgeExpiredTrashAndSpam } from './services/storage.service.ts';

export function startServer(): void {
  void cleanupStaleTempAndCodes();
  purgeExpiredTrashAndSpam().catch(() => {});
  const cleanupTimer = setInterval(() => {
    void cleanupStaleTempAndCodes();
    purgeExpiredTrashAndSpam().catch(() => {});
  }, 30 * 60 * 1000);
  cleanupTimer.unref();

  const server = app.listen(config.port, config.host, () => {
    console.log(
      `PocketDrive server listening on http://${config.host}:${config.port} (${os.platform()} ${os.arch()}, Node ${process.version})`,
    );
  });
  server.keepAliveTimeout = 65_000;
  server.headersTimeout = 66_000;

  const shutdown = (signal: string) => {
    console.log(`Received ${signal}, shutting down cleanly...`);
    clearInterval(cleanupTimer);
    server.close(() => {
      try {
        db.close();
      } catch {
        // ignore close errors
      }
      process.exit(0);
    });
    setTimeout(() => process.exit(0), 5000).unref();
  };

  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('SIGINT', () => shutdown('SIGINT'));
}
