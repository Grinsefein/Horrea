import type { Express } from 'express';

function dashboardHtml(): string {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PocketDrive Self-Hosted Server</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #f0f4f9; color: #1f1f1f; margin: 0; padding: 24px; display: flex; justify-content: center; }
    .shell { max-width: 520px; width: 100%; background: #fff; border-radius: 24px; padding: 28px; box-shadow: 0 8px 32px rgba(11,87,208,0.08); }
    h1 { margin: 0 0 6px; font-size: 22px; color: #0b57d0; }
    p { color: #444746; font-size: 14px; line-height: 1.5; }
    label { display: block; font-size: 13px; font-weight: 600; margin-top: 14px; }
    input { width: 100%; box-sizing: border-box; padding: 10px 12px; border: 1px solid #c4c7c5; border-radius: 12px; margin-top: 6px; font-size: 14px; }
    button { margin-top: 16px; background: #0b57d0; color: #fff; border: 0; border-radius: 999px; padding: 11px 20px; font-weight: 600; cursor: pointer; }
    button.secondary { background: #e9eef6; color: #001d35; margin-left: 8px; }
    .qr-box { margin-top: 20px; padding: 18px; border-radius: 16px; background: #f8fafd; border: 1px solid #e1e3e1; text-align: center; }
    .hidden { display: none; }
    .msg { margin-top: 12px; font-size: 13px; color: #b3261e; }
  </style>
</head>
<body>
  <div class="shell">
    <h1>PocketDrive Server</h1>
    <p>Sign in or claim your admin account to generate a QR quick-connect code for the PocketDrive Android app.</p>

    <div id="authSection">
      <label>Username or email</label>
      <input id="username" placeholder="alex" autocomplete="username" />
      <label>Password</label>
      <input id="password" type="password" placeholder="At least 8 characters" autocomplete="current-password" />
      <div id="passcodeWrap" class="hidden">
        <label>Admin Setup Passcode (from server env)</label>
        <input id="adminPasscode" type="password" placeholder="ADMIN_PASSCODE" />
      </div>
      <div>
        <button id="loginBtn">Sign In</button>
        <button id="registerBtn" class="secondary">Create / Claim Account</button>
      </div>
      <div id="authMsg" class="msg"></div>
    </div>

    <div id="pairSection" class="qr-box hidden">
      <strong id="welcomeText"></strong>
      <p>Open PocketDrive on Android &rarr; Scan Server QR</p>
      <img id="qrImg" alt="Server QR Pairing Code" width="240" height="240" />
      <div>
        <button id="refreshQrBtn">Refresh QR Code</button>
        <button id="logoutBtn" class="secondary">Sign Out</button>
      </div>
    </div>
  </div>
  <script>
    let sessionToken = null;
    const authSection = document.getElementById('authSection');
    const pairSection = document.getElementById('pairSection');
    const passcodeWrap = document.getElementById('passcodeWrap');
    const authMsg = document.getElementById('authMsg');

    fetch('/api/auth/status').then(r => r.json()).then(st => {
      if (st.passcodeConfigured) passcodeWrap.classList.remove('hidden');
    });

    async function authenticate(endpoint) {
      authMsg.textContent = '';
      const identifier = document.getElementById('username').value.trim();
      const password = document.getElementById('password').value;
      const adminPasscode = document.getElementById('adminPasscode').value;
      const payload = endpoint.endsWith('/register')
        ? { username: identifier, password, adminPasscode }
        : { identifier, username: identifier, password };
      const res = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      if (!res.ok) {
        authMsg.textContent = data.error || 'Authentication failed';
        return;
      }
      sessionToken = data.token;
      document.getElementById('welcomeText').textContent = 'Signed in as ' + (data.user.username || data.user.email || data.user.name);
      authSection.classList.add('hidden');
      pairSection.classList.remove('hidden');
      await loadQr();
    }

    async function loadQr() {
      const res = await fetch('/api/auth/pair-token', {
        method: 'POST',
        headers: { 'Authorization': 'Bearer ' + sessionToken }
      });
      if (!res.ok) return;
      const data = await res.json();
      document.getElementById('qrImg').src = data.qrDataUrl;
    }

    document.getElementById('loginBtn').onclick = () => authenticate('/api/auth/login');
    document.getElementById('registerBtn').onclick = () => authenticate('/api/auth/register');
    document.getElementById('refreshQrBtn').onclick = loadQr;
    document.getElementById('logoutBtn').onclick = () => {
      sessionToken = null;
      pairSection.classList.add('hidden');
      authSection.classList.remove('hidden');
    };
  </script>
</body>
</html>`;
}

export function registerPagesRoutes(app: Express): void {
  app.get('/', (_req, res) => {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.send(dashboardHtml());
  });
}
