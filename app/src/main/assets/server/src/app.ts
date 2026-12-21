import express from 'express';
import {
  apiNotFoundHandler,
  createAuthMiddleware,
  createAuthRouter,
  createHealthRouter,
  errorHandler,
} from './shared/index.ts';
import { APP_ID, SERVICE_NAME, VERSION } from './constants.ts';
import { authService } from './services/auth.ts';
import { registerLegacyAuthRoutes } from './controllers/auth.controller.ts';
import { registerFilesRoutes } from './controllers/files.controller.ts';
import { registerSharesRoutes } from './controllers/shares.controller.ts';
import { registerPagesRoutes } from './controllers/pages.controller.ts';
import { registerWebDavRoutes } from './controllers/webdav.controller.ts';

export const app = express();
app.set('trust proxy', 1);
app.disable('x-powered-by');

// Built-in WebDAV endpoint for desktop OS network mounting (Android uses native REST delta sync)
registerWebDavRoutes(app);

app.use(express.json({ limit: '10mb' }));
app.use(express.text({ type: ['text/*', 'application/json', 'application/javascript'], limit: '10mb' }));

// Health & Server Diagnostics
app.use(
  createHealthRouter({
    app: APP_ID,
    service: SERVICE_NAME,
    version: VERSION,
    allowRegistration: authService.allowRegistration,
    extra: () => ({
      name: 'PocketDrive Server',
      engine: 'node:sqlite-wal',
      uptimeSec: Math.round(process.uptime()),
    }),
  }),
);

const authMiddleware = createAuthMiddleware({ service: authService });
app.use(
  '/api/v1/auth',
  createAuthRouter({ service: authService, requireAuth: authMiddleware.requireAuth }),
);
registerLegacyAuthRoutes(app, authMiddleware.requireAuth);
registerFilesRoutes(app, authMiddleware.requireAuth);
registerSharesRoutes(app, authMiddleware.requireAuth);
registerPagesRoutes(app);

// Consistent JSON error handling for malformed JSON payloads / upload size limits
app.use(apiNotFoundHandler);
app.use(errorHandler);
