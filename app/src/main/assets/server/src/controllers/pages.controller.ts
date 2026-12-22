import type { Express } from 'express';

export function dashboardHtml(): string {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>PocketDrive</title>
  <style>
    :root {
      --bg: #f0f4f9;
      --surface: #ffffff;
      --surface-alt: #f8fafd;
      --border: #dfe3e8;
      --text: #1f1f1f;
      --muted: #5f6368;
      --primary: #0b57d0;
      --primary-soft: #e8f0fe;
      --danger: #b3261e;
      --radius: 22px;
    }
    * { box-sizing: border-box; }
    body {
      font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: radial-gradient(circle at top left, #e8f0fe 0%, var(--bg) 42%, #eef2f7 100%);
      color: var(--text);
      margin: 0;
      min-height: 100vh;
      padding: 24px 16px 40px;
      display: flex;
      justify-content: center;
      align-items: flex-start;
    }
    .auth-shell {
      max-width: 480px;
      width: 100%;
      margin-top: 40px;
      background: var(--surface);
      border-radius: 26px;
      padding: 30px;
      box-shadow: 0 14px 40px rgba(11, 87, 208, 0.09);
      border: 1px solid rgba(11, 87, 208, 0.08);
    }
    .dash-shell {
      max-width: 1120px;
      width: 100%;
      display: flex;
      flex-direction: column;
      gap: 20px;
    }
    .topbar {
      background: var(--surface);
      border-radius: var(--radius);
      padding: 18px 22px;
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      align-items: center;
      justify-content: space-between;
      box-shadow: 0 6px 24px rgba(15, 23, 42, 0.05);
      border: 1px solid var(--border);
    }
    .brand { display: flex; align-items: center; gap: 12px; }
    .brand-dot {
      width: 38px; height: 38px; border-radius: 12px;
      background: linear-gradient(135deg, #0b57d0, #4285f4);
      color: #fff; font-weight: 800; font-size: 16px;
      display: grid; place-items: center;
    }
    h1 { margin: 0; font-size: 20px; color: var(--primary); }
    h2 { margin: 0; font-size: 16px; font-weight: 700; }
    p { color: var(--muted); font-size: 14px; line-height: 1.5; margin: 6px 0 0; }
    .subtitle { font-size: 13px; color: var(--muted); margin-top: 2px; }
    .grid {
      display: grid;
      grid-template-columns: minmax(0, 1.65fr) minmax(300px, 1fr);
      gap: 20px;
      align-items: start;
    }
    @media (max-width: 880px) {
      .grid { grid-template-columns: 1fr; }
    }
    .card {
      background: var(--surface);
      border-radius: var(--radius);
      padding: 22px;
      border: 1px solid var(--border);
      box-shadow: 0 8px 28px rgba(15, 23, 42, 0.045);
    }
    label { display: block; font-size: 13px; font-weight: 600; margin-top: 14px; }
    input {
      width: 100%;
      padding: 10px 12px;
      border: 1px solid #c4c7c5;
      border-radius: 12px;
      margin-top: 6px;
      font-size: 14px;
      outline: none;
    }
    input:focus { border-color: var(--primary); box-shadow: 0 0 0 3px rgba(11, 87, 208, 0.14); }
    button {
      background: var(--primary);
      color: #fff;
      border: 0;
      border-radius: 999px;
      padding: 10px 18px;
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
      transition: transform 0.12s ease, opacity 0.15s ease;
    }
    button:hover { opacity: 0.92; }
    button:active { transform: scale(0.98); }
    button.secondary { background: #e9eef6; color: #001d35; }
    button.chip {
      padding: 6px 12px;
      font-size: 12px;
      background: var(--surface-alt);
      color: var(--muted);
      border: 1px solid var(--border);
    }
    button.chip.active {
      background: var(--primary-soft);
      color: var(--primary);
      border-color: rgba(11, 87, 208, 0.3);
    }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .auth-actions { margin-top: 18px; display: flex; flex-wrap: wrap; gap: 8px; }
    .qr-box {
      margin-top: 14px;
      padding: 18px;
      border-radius: 16px;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      text-align: center;
    }
    .qr-box img { border-radius: 12px; background: #fff; padding: 8px; border: 1px solid var(--border); }
    .hidden { display: none !important; }
    .msg { margin-top: 12px; font-size: 13px; color: var(--danger); }
    .kpi-grid {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: 10px;
      margin: 16px 0;
    }
    @media (max-width: 560px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
    .kpi {
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 12px;
    }
    .kpi-label { font-size: 11px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.04em; font-weight: 600; }
    .kpi-val { font-size: 18px; font-weight: 700; margin-top: 4px; }
    .quota-track {
      width: 100%; height: 10px; border-radius: 999px;
      background: #e8edf4; overflow: hidden; margin: 6px 0 18px;
    }
    .quota-fill {
      height: 100%; border-radius: 999px;
      background: linear-gradient(90deg, #0b57d0, #4285f4);
      transition: width 0.45s cubic-bezier(0.22, 1, 0.36, 1);
    }
    .charts-row {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 16px;
      align-items: stretch;
    }
    .charts-row.single { grid-template-columns: 1fr; }
    @media (max-width: 680px) { .charts-row { grid-template-columns: 1fr; } }
    .chart-panel {
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 14px;
      min-height: 290px;
      display: flex;
      flex-direction: column;
    }
    .chart-title { font-size: 13px; font-weight: 700; margin-bottom: 6px; color: var(--text); }
    .legend-list { margin-top: 14px; display: flex; flex-direction: column; gap: 6px; }
    .legend-row {
      display: flex; align-items: center; justify-content: space-between;
      padding: 8px 12px; border-radius: 12px; border: 1px solid transparent;
      cursor: pointer; transition: background 0.15s ease, border-color 0.15s ease;
      font-size: 13px;
    }
    .legend-row:hover { background: #f3f6fb; }
    .legend-row.selected { background: var(--primary-soft); border-color: rgba(11, 87, 208, 0.28); }
    .legend-left { display: flex; align-items: center; gap: 10px; min-width: 0; }
    .swatch { width: 10px; height: 10px; border-radius: 999px; flex: 0 0 auto; }
    .mono { font-variant-numeric: tabular-nums; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
    .pill-row { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
    .pill {
      font-size: 12px; color: var(--muted); background: var(--surface-alt);
      border: 1px solid var(--border); border-radius: 999px; padding: 5px 12px;
    }
    .fallback-bar-wrap { margin-top: 8px; display: flex; flex-direction: column; gap: 10px; }
    .fallback-bar-track { height: 8px; border-radius: 999px; background: #e8edf4; overflow: hidden; margin-top: 4px; }
    .fallback-bar-fill { height: 100%; border-radius: 999px; transition: width 0.35s ease; }
    .empty-chart {
      flex: 1; display: grid; place-items: center; text-align: center;
      color: var(--muted); font-size: 13px; padding: 24px;
    }
    .grpc-badge {
      display: inline-flex; align-items: center; gap: 8px;
      padding: 7px 14px; border-radius: 999px;
      border: 1px solid var(--border); background: var(--surface-alt);
      color: var(--text); font-size: 12px; font-weight: 600;
      cursor: pointer; transition: all 0.2s ease;
    }
    .grpc-badge:hover { transform: translateY(-1px); box-shadow: 0 4px 14px rgba(11, 87, 208, 0.12); }
    .grpc-badge.live { background: #e6f4ea; border-color: #a8dab5; color: #137333; }
    .grpc-badge.streaming { background: #e8f0fe; border-color: #aecbfa; color: #0b57d0; }
    .grpc-badge.connecting { background: #fef7e0; border-color: #fde293; color: #b06000; }
    .grpc-badge.offline { background: #fce8e6; border-color: #f6aea9; color: #b3261e; }
    .grpc-dot {
      width: 9px; height: 9px; border-radius: 999px; background: #5f6368;
      position: relative; flex: 0 0 auto;
    }
    .grpc-badge.live .grpc-dot { background: #1e8e3e; animation: grpcPulse 2s ease-in-out infinite; }
    .grpc-badge.streaming .grpc-dot { background: #0b57d0; animation: grpcPulseFast 1s ease-in-out infinite; }
    .grpc-badge.connecting .grpc-dot { background: #f9ab00; animation: grpcPulseFast 1.2s ease-in-out infinite; }
    .grpc-badge.offline .grpc-dot { background: #d93025; }
    @keyframes grpcPulse {
      0%, 100% { box-shadow: 0 0 0 0 rgba(30, 142, 62, 0.45); }
      50% { box-shadow: 0 0 0 6px rgba(30, 142, 62, 0); }
    }
    @keyframes grpcPulseFast {
      0%, 100% { box-shadow: 0 0 0 0 rgba(11, 87, 208, 0.5); transform: scale(1); }
      50% { box-shadow: 0 0 0 7px rgba(11, 87, 208, 0); transform: scale(1.12); }
    }
    .grpc-meta {
      display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 10px;
    }
    .grpc-stat {
      background: var(--surface-alt); border: 1px solid var(--border);
      border-radius: 10px; padding: 8px 10px;
    }
    .grpc-stat-label { font-size: 10px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.04em; }
    .grpc-stat-val { font-size: 13px; font-weight: 700; margin-top: 2px; font-variant-numeric: tabular-nums; }
  </style>
</head>
<body>
  <div id="authSection" class="auth-shell">
    <h1>PocketDrive</h1>
    <p id="authSubtitle">Sign in or create your account in the browser. New accounts are always created here on PocketDrive Web.</p>
    <div id="appAuthBanner" class="hidden" style="margin-top:12px;padding:10px 12px;border-radius:12px;background:var(--primary-soft);color:var(--primary);font-size:13px;font-weight:600;">
      Sign in or create an account to link your PocketDrive Android app.
    </div>
    <label>Email or username</label>
    <input id="username" placeholder="alex or alex@example.com" autocomplete="username" />
    <label>Password</label>
    <input id="password" type="password" placeholder="At least 8 characters" autocomplete="current-password" />
    <div id="passcodeWrap" class="hidden">
      <label>Admin Setup Passcode (from server env)</label>
      <input id="adminPasscode" type="password" placeholder="ADMIN_PASSCODE" />
    </div>
    <div class="auth-actions">
      <button id="loginBtn">Sign In</button>
      <button id="registerBtn" class="secondary">Create Account</button>
    </div>
    <div id="authMsg" class="msg"></div>
  </div>

  <div id="appApproveSection" class="auth-shell hidden">
    <h1>Link PocketDrive App</h1>
    <p id="approveSubtitle">You are signed in. Tap below to authorize your Android app or enter this one-time code.</p>
    <div class="qr-box">
      <div style="font-size:11px;font-weight:700;color:var(--muted);letter-spacing:0.06em;text-transform:uppercase;">One-time sign-in code</div>
      <div id="approveCode" class="mono" style="font-size:26px;font-weight:800;letter-spacing:0.12em;margin:8px 0 12px;color:var(--primary);">&mdash;</div>
      <img id="approveQrImg" alt="App Sign-In QR Code" width="190" height="190" />
      <div style="margin-top:14px;display:flex;flex-wrap:wrap;gap:8px;justify-content:center;">
        <a id="openAppBtn" href="#" style="text-decoration:none;"><button type="button">Open PocketDrive App</button></a>
        <button id="copyCodeBtn" class="secondary" type="button">Copy Code</button>
      </div>
      <div style="margin-top:10px;">
        <button id="continueToWebBtn" class="secondary" type="button">Open Web Dashboard</button>
      </div>
    </div>
    <div id="approveMsg" class="msg"></div>
  </div>

  <div id="dashboardSection" class="dash-shell hidden">
    <div class="topbar">
      <div class="brand">
        <div class="brand-dot">PD</div>
        <div>
          <h1>PocketDrive Server Dashboard</h1>
          <div id="welcomeText" class="subtitle">Signed in</div>
        </div>
      </div>
      <div class="actions">
        <button id="grpcHeaderBadge" class="grpc-badge connecting" type="button" title="Click to send live gRPC Ping probe">
          <span class="grpc-dot"></span>
          <span id="grpcBadgeText">gRPC H2 &middot; Connecting&hellip;</span>
        </button>
        <button id="refreshAllBtn" class="secondary">Refresh Stats</button>
        <button id="logoutBtn" class="secondary">Sign Out</button>
      </div>
    </div>

    <div class="grid">
      <div class="card">
        <div style="display:flex;flex-wrap:wrap;gap:10px;justify-content:space-between;align-items:center;">
          <div>
            <h2>Storage Breakdown</h2>
            <p class="subtitle">Live usage by category and file type powered by Recharts</p>
          </div>
          <div id="chartMountControls" class="actions"></div>
        </div>
        <div id="storageChartRoot">
          <p class="subtitle" style="margin-top:16px;">Loading storage analytics&hellip;</p>
        </div>
      </div>

      <div class="card">
        <h2>Android Quick-Connect</h2>
        <p class="subtitle">Open PocketDrive on Android &rarr; Scan Server QR to pair instantly.</p>
        <div class="qr-box">
          <img id="qrImg" alt="Server QR Pairing Code" width="220" height="220" />
          <div style="margin-top:14px;">
            <button id="refreshQrBtn">Refresh QR Code</button>
          </div>
        </div>
        <div style="margin-top:18px;padding-top:16px;border-top:1px solid var(--border);">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <h2>gRPC Bidirectional Sync</h2>
            <span id="grpcCardStatePill" class="pill" style="font-size:11px;">HTTP/2</span>
          </div>
          <p class="subtitle">Full-duplex HTTP/2 Protobuf streaming for instant cross-device delta sync.</p>
          <div id="grpcEndpointBox" class="mono" style="margin-top:10px;padding:10px 12px;border-radius:12px;background:var(--surface-alt);border:1px solid var(--border);word-break:break-all;">grpc://localhost:50051</div>
          <div class="grpc-meta">
            <div class="grpc-stat"><div class="grpc-stat-label">Active Streams</div><div id="grpcActiveStreams" class="grpc-stat-val">0</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">RTT Latency</div><div id="grpcLatency" class="grpc-stat-val">&mdash;</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">Frames In / Out</div><div id="grpcFrames" class="grpc-stat-val">0 / 0</div></div>
            <div class="grpc-stat"><div class="grpc-stat-label">Sync Cursor</div><div id="grpcCursor" class="grpc-stat-val">0</div></div>
          </div>
          <div style="margin-top:10px;display:flex;gap:8px;align-items:center;">
            <button id="grpcPingBtn" class="secondary" type="button">Test gRPC Ping</button>
            <span id="grpcPingMsg" class="subtitle" style="margin:0;font-size:12px;"></span>
          </div>
        </div>
      </div>
    </div>
  </div>

  <script crossorigin src="https://unpkg.com/react@18.3.1/umd/react.production.min.js"></script>
  <script crossorigin src="https://unpkg.com/react-dom@18.3.1/umd/react-dom.production.min.js"></script>
  <script crossorigin src="https://unpkg.com/prop-types@15.8.1/prop-types.min.js"></script>
  <script crossorigin src="https://unpkg.com/recharts@2.12.7/umd/Recharts.js"></script>
  <script>
    let sessionToken = null;
    let breakdownRoot = null;
    let latestBreakdown = null;

    const authSection = document.getElementById('authSection');
    const dashboardSection = document.getElementById('dashboardSection');
    const passcodeWrap = document.getElementById('passcodeWrap');
    const authMsg = document.getElementById('authMsg');
    let grpcEventSource = null;
    let grpcPollTimer = null;

    function updateGrpcUi(st) {
      const badge = document.getElementById('grpcHeaderBadge');
      const badgeText = document.getElementById('grpcBadgeText');
      const endpointBox = document.getElementById('grpcEndpointBox');
      const cardPill = document.getElementById('grpcCardStatePill');
      if (!badge || !badgeText || !st) return;

      const streams = Number(st.activeStreams) || 0;
      const lat = Number(st.avgLatencyMs) || 0;
      const isStreaming = st.state === 'streaming' || streams > 0;
      const isReady = st.enabled && st.state !== 'offline';

      badge.className = 'grpc-badge ' + (isStreaming ? 'streaming' : isReady ? 'live' : 'offline');
      if (isStreaming) {
        badgeText.textContent = 'gRPC H2 · ' + streams + ' active' + (lat > 0 ? ' · ' + lat + ' ms' : '');
      } else if (isReady) {
        badgeText.textContent = 'gRPC H2 · Ready' + (lat > 0 ? ' · ' + lat + ' ms' : '');
      } else {
        badgeText.textContent = 'gRPC · Offline';
      }

      if (endpointBox) {
        const port = st.grpcPort || 50051;
        endpointBox.textContent = 'grpc://' + window.location.hostname + ':' + port;
      }
      if (cardPill) cardPill.textContent = (st.transport || 'h2c').toUpperCase();
      const sEl = document.getElementById('grpcActiveStreams');
      const lEl = document.getElementById('grpcLatency');
      const fEl = document.getElementById('grpcFrames');
      const cEl = document.getElementById('grpcCursor');
      if (sEl) sEl.textContent = String(streams);
      if (lEl) lEl.textContent = lat > 0 ? lat + ' ms' : '—';
      if (fEl) fEl.textContent = (st.totalFramesIn || 0) + ' / ' + (st.totalFramesOut || 0);
      if (cEl) cEl.textContent = String(st.latestCursor || 0);
    }

    async function fetchGrpcStatus() {
      try {
        const res = await fetch('/api/grpc/status');
        if (!res.ok) throw new Error('HTTP ' + res.status);
        updateGrpcUi(await res.json());
      } catch {
        const badge = document.getElementById('grpcHeaderBadge');
        const badgeText = document.getElementById('grpcBadgeText');
        if (badge) badge.className = 'grpc-badge offline';
        if (badgeText) badgeText.textContent = 'gRPC · Reconnecting…';
      }
    }

    function connectGrpcLiveStream() {
      if (grpcEventSource) { try { grpcEventSource.close(); } catch {} grpcEventSource = null; }
      if (grpcPollTimer) { clearInterval(grpcPollTimer); grpcPollTimer = null; }
      fetchGrpcStatus();
      if (window.EventSource) {
        grpcEventSource = new EventSource('/api/grpc/stream');
        grpcEventSource.addEventListener('grpc-status', (ev) => {
          try { updateGrpcUi(JSON.parse(ev.data)); } catch {}
        });
        grpcEventSource.onerror = () => {
          if (!grpcPollTimer) grpcPollTimer = setInterval(fetchGrpcStatus, 4000);
        };
      } else {
        grpcPollTimer = setInterval(fetchGrpcStatus, 4000);
      }
    }

    async function sendGrpcBinaryPing() {
      const msgEl = document.getElementById('grpcPingMsg');
      if (msgEl) msgEl.textContent = 'Pinging…';
      const t0 = performance.now();
      try {
        // 5-byte gRPC frame carrying PingRequest(client_sent_ms=Date.now())
        let v = BigInt(Date.now());
        const payload = [0x08];
        while (v >= 0x80n) { payload.push(Number((v & 0x7fn) | 0x80n)); v >>= 7n; }
        payload.push(Number(v));
        const len = payload.length;
        const frame = new Uint8Array([0, (len >>> 24) & 255, (len >>> 16) & 255, (len >>> 8) & 255, len & 255, ...payload]);
        const res = await fetch('/pocketdrive.sync.v1.DriveSyncService/Ping', {
          method: 'POST',
          headers: { 'Content-Type': 'application/grpc-web+proto' },
          body: frame
        });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        await res.arrayBuffer();
        const rtt = Math.max(0.1, performance.now() - t0).toFixed(1);
        if (msgEl) msgEl.textContent = 'Pong · ' + rtt + ' ms';
        await fetchGrpcStatus();
      } catch (err) {
        if (msgEl) msgEl.textContent = 'Ping failed';
      }
    }

    function formatBytes(bytes) {
      const val = Math.max(0, Number(bytes) || 0);
      if (val < 1024) return val + ' B';
      if (val < 1024 * 1024) return (val / 1024).toFixed(1) + ' KB';
      if (val < 1024 * 1024 * 1024) return (val / (1024 * 1024)).toFixed(1) + ' MB';
      return (val / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
    }

    fetch('/api/v1/auth/status').then(r => r.json()).then(st => {
      if (st.passcodeConfigured) passcodeWrap.classList.remove('hidden');
    }).catch(() => {});

    function renderFallbackBreakdown(container, data) {
      const cats = Array.isArray(data.categories) ? data.categories : [];
      const usedPct = data.totalBytes > 0 ? Math.min(100, (data.usedBytes / data.totalBytes) * 100) : 0;
      container.innerHTML =
        '<div class="kpi-grid">' +
          '<div class="kpi"><div class="kpi-label">Used</div><div class="kpi-val">' + formatBytes(data.usedBytes) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Free</div><div class="kpi-val">' + formatBytes(data.freeBytes) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Files</div><div class="kpi-val">' + (data.fileCount || 0) + '</div></div>' +
          '<div class="kpi"><div class="kpi-label">Folders</div><div class="kpi-val">' + (data.folderCount || 0) + '</div></div>' +
        '</div>' +
        '<div class="quota-track"><div class="quota-fill" style="width:' + usedPct.toFixed(1) + '%"></div></div>' +
        '<p class="subtitle">Recharts script could not load offline; displaying live category bars instead.</p>' +
        '<div class="fallback-bar-wrap">' +
          cats.map(c =>
            '<div>' +
              '<div style="display:flex;justify-content:space-between;font-size:13px;">' +
                '<span><span class="swatch" style="display:inline-block;margin-right:8px;background:' + c.color + '"></span>' + c.label + ' (' + c.fileCount + ')</span>' +
                '<span class="mono">' + formatBytes(c.bytes) + ' &middot; ' + c.percent + '%</span>' +
              '</div>' +
              '<div class="fallback-bar-track"><div class="fallback-bar-fill" style="width:' + Math.max(0, Math.min(100, c.percent)) + '%;background:' + c.color + '"></div></div>' +
            '</div>'
          ).join('') +
        '</div>';
    }

    function StorageDashboardApp({ data }) {
      const h = React.createElement;
      const [mode, setMode] = React.useState('both');
      const [selectedCategory, setSelectedCategory] = React.useState(null);
      const R = window.Recharts;

      const categories = Array.isArray(data.categories) ? data.categories : [];
      const nonZeroCats = categories.filter(c => c.bytes > 0);
      const fileTypes = Array.isArray(data.byFileType) ? data.byFileType.filter(t => t.bytes > 0) : [];
      const usedPct = data.totalBytes > 0 ? Math.min(100, (data.usedBytes / data.totalBytes) * 100) : 0;

      const activeCategoryObj = selectedCategory ? categories.find(c => c.key === selectedCategory) : null;
      const filteredTypes = selectedCategory
        ? fileTypes.filter(t => t.category === selectedCategory)
        : fileTypes;

      const modeButtons = [
        ['both', 'Overview'],
        ['category', 'By Category'],
        ['type', 'By File Type']
      ].map(([key, label]) =>
        h('button', {
          key,
          className: 'chip' + (mode === key ? ' active' : ''),
          onClick: () => setMode(key)
        }, label)
      );

      const controlsMount = document.getElementById('chartMountControls');
      const controlsPortal = controlsMount && window.ReactDOM.createPortal
        ? ReactDOM.createPortal(modeButtons, controlsMount)
        : null;

      const customPieTooltip = ({ active, payload }) => {
        if (!active || !payload || !payload.length) return null;
        const item = payload[0].payload;
        return h('div', {
          style: {
            background: '#fff', border: '1px solid #dfe3e8', borderRadius: 12,
            padding: '8px 12px', boxShadow: '0 6px 20px rgba(0,0,0,0.08)', fontSize: 12
          }
        },
          h('div', { style: { fontWeight: 700, marginBottom: 2 } }, item.label),
          h('div', { className: 'mono' }, formatBytes(item.bytes) + ' (' + item.percent + '%)'),
          h('div', { style: { color: '#5f6368', marginTop: 2 } }, item.fileCount + (item.fileCount === 1 ? ' file' : ' files'))
        );
      };

      const customBarTooltip = ({ active, payload }) => {
        if (!active || !payload || !payload.length) return null;
        const item = payload[0].payload;
        return h('div', {
          style: {
            background: '#fff', border: '1px solid #dfe3e8', borderRadius: 12,
            padding: '8px 12px', boxShadow: '0 6px 20px rgba(0,0,0,0.08)', fontSize: 12
          }
        },
          h('div', { style: { fontWeight: 700, marginBottom: 2 } }, item.label),
          h('div', { className: 'mono' }, formatBytes(item.bytes) + ' · ' + item.percent + '%'),
          h('div', { style: { color: '#5f6368', marginTop: 2 } }, item.fileCount + (item.fileCount === 1 ? ' file' : ' files'))
        );
      };

      const donutPanel = h('div', { className: 'chart-panel', key: 'donut' },
        h('div', { className: 'chart-title' },
          activeCategoryObj ? ('Category · ' + activeCategoryObj.label) : 'Used space by category'
        ),
        nonZeroCats.length === 0
          ? h('div', { className: 'empty-chart' }, 'No active files yet — upload from PocketDrive Android to see live charts.')
          : h('div', { style: { width: '100%', height: 240 } },
              h(R.ResponsiveContainer, { width: '100%', height: '100%' },
                h(R.PieChart, null,
                  h(R.Pie, {
                    data: nonZeroCats,
                    dataKey: 'bytes',
                    nameKey: 'label',
                    cx: '50%',
                    cy: '50%',
                    innerRadius: 58,
                    outerRadius: 90,
                    paddingAngle: 2,
                    stroke: '#ffffff',
                    strokeWidth: 2,
                    onClick: (entry) => setSelectedCategory(prev => prev === entry.key ? null : entry.key)
                  },
                    nonZeroCats.map((entry) =>
                      h(R.Cell, {
                        key: entry.key,
                        fill: entry.color,
                        fillOpacity: !selectedCategory || selectedCategory === entry.key ? 1 : 0.28,
                        style: { cursor: 'pointer' }
                      })
                    )
                  ),
                  h(R.Tooltip, { content: customPieTooltip })
                )
              )
            )
      );

      const barPanel = h('div', { className: 'chart-panel', key: 'bar' },
        h('div', { className: 'chart-title' },
          activeCategoryObj ? ('File types in ' + activeCategoryObj.label) : 'Top file types by space'
        ),
        filteredTypes.length === 0
          ? h('div', { className: 'empty-chart' }, 'No files in this selection yet.')
          : h('div', { style: { width: '100%', height: 240 } },
              h(R.ResponsiveContainer, { width: '100%', height: '100%' },
                h(R.BarChart, { data: filteredTypes, margin: { top: 8, right: 8, left: 0, bottom: 8 } },
                  h(R.CartesianGrid, { strokeDasharray: '3 3', stroke: '#e5e9f0', vertical: false }),
                  h(R.XAxis, { dataKey: 'label', tick: { fontSize: 11, fill: '#5f6368' }, axisLine: false, tickLine: false }),
                  h(R.YAxis, {
                    tickFormatter: formatBytes,
                    tick: { fontSize: 11, fill: '#5f6368' },
                    axisLine: false,
                    tickLine: false,
                    width: 64
                  }),
                  h(R.Tooltip, { content: customBarTooltip, cursor: { fill: 'rgba(11,87,208,0.06)' } }),
                  h(R.Bar, { dataKey: 'bytes', radius: [8, 8, 0, 0], maxBarSize: 42 },
                    filteredTypes.map((entry) =>
                      h(R.Cell, { key: entry.key, fill: entry.color })
                    )
                  )
                )
              )
            )
      );

      const panels = mode === 'category' ? [donutPanel] : mode === 'type' ? [barPanel] : [donutPanel, barPanel];

      return h(React.Fragment, null,
        controlsPortal,
        h('div', { className: 'kpi-grid' },
          h('div', { className: 'kpi' },
            h('div', { className: 'kpi-label' }, 'Used Space'),
            h('div', { className: 'kpi-val' }, formatBytes(data.usedBytes))
          ),
          h('div', { className: 'kpi' },
            h('div', { className: 'kpi-label' }, 'Available'),
            h('div', { className: 'kpi-val' }, formatBytes(data.freeBytes))
          ),
          h('div', { className: 'kpi' },
            h('div', { className: 'kpi-label' }, 'Active Files'),
            h('div', { className: 'kpi-val' }, String(data.fileCount || 0))
          ),
          h('div', { className: 'kpi' },
            h('div', { className: 'kpi-label' }, 'Quota Used'),
            h('div', { className: 'kpi-val' }, usedPct.toFixed(1) + '%')
          )
        ),
        h('div', { className: 'quota-track' },
          h('div', { className: 'quota-fill', style: { width: usedPct.toFixed(1) + '%' } })
        ),
        h('div', { className: 'charts-row' + (mode !== 'both' ? ' single' : '') }, panels),
        h('div', { className: 'legend-list' },
          categories.map(cat =>
            h('div', {
              key: cat.key,
              className: 'legend-row' + (selectedCategory === cat.key ? ' selected' : ''),
              onClick: () => setSelectedCategory(prev => prev === cat.key ? null : cat.key)
            },
              h('div', { className: 'legend-left' },
                h('span', { className: 'swatch', style: { background: cat.color } }),
                h('strong', { style: { fontWeight: 600 } }, cat.label),
                h('span', { style: { color: '#5f6368', fontSize: 12 } }, cat.fileCount + (cat.fileCount === 1 ? ' file' : ' files'))
              ),
              h('div', { className: 'mono' }, formatBytes(cat.bytes) + ' · ' + cat.percent + '%')
            )
          )
        ),
        h('div', { className: 'pill-row' },
          h('span', { className: 'pill' }, 'Folders: ' + (data.folderCount || 0)),
          h('span', { className: 'pill' }, 'Trash: ' + formatBytes(data.trashedBytes || 0) + ' (' + (data.trashedCount || 0) + ')'),
          h('span', { className: 'pill' }, 'Spam: ' + formatBytes(data.spamBytes || 0) + ' (' + (data.spamCount || 0) + ')'),
          h('span', { className: 'pill' }, 'Total Quota: ' + formatBytes(data.totalBytes || 0))
        )
      );
    }

    async function loadStorageBreakdown() {
      const container = document.getElementById('storageChartRoot');
      if (!sessionToken) return;
      try {
        const res = await fetch('/api/storage/breakdown', {
          headers: { 'Authorization': 'Bearer ' + sessionToken }
        });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        latestBreakdown = await res.json();
        if (window.React && window.ReactDOM && window.Recharts) {
          if (!breakdownRoot && window.ReactDOM.createRoot) {
            breakdownRoot = window.ReactDOM.createRoot(container);
          }
          if (breakdownRoot) {
            breakdownRoot.render(React.createElement(StorageDashboardApp, { data: latestBreakdown }));
          } else {
            window.ReactDOM.render(React.createElement(StorageDashboardApp, { data: latestBreakdown }), container);
          }
        } else {
          renderFallbackBreakdown(container, latestBreakdown);
        }
      } catch (err) {
        container.innerHTML = '<p class="msg">Unable to load storage breakdown: ' + (err && err.message ? err.message : 'Request failed') + '</p>';
      }
    }

    const urlParams = new URLSearchParams(window.location.search);
    const challengeParam = urlParams.get('code_challenge') || '';
    const stateParam = urlParams.get('state') || '';
    const hasAppChallenge = Boolean(challengeParam && stateParam);
    if (hasAppChallenge) {
      const banner = document.getElementById('appAuthBanner');
      if (banner) banner.classList.remove('hidden');
    }

    async function showAppApproval() {
      const approveSection = document.getElementById('appApproveSection');
      const approveMsg = document.getElementById('approveMsg');
      authSection.classList.add('hidden');
      dashboardSection.classList.add('hidden');
      approveSection.classList.remove('hidden');
      try {
        const res = await fetch('/api/v1/auth/app-challenge/approve', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'Authorization': 'Bearer ' + sessionToken,
            'X-PocketDrive-Client': 'web'
          },
          body: JSON.stringify({ codeChallenge: challengeParam, state: stateParam })
        });
        const data = await res.json();
        if (!res.ok) throw new Error(data.error || 'Could not authorize app');
        document.getElementById('approveCode').textContent = data.displayCode;
        document.getElementById('approveQrImg').src = data.qrDataUrl;
        const openBtn = document.getElementById('openAppBtn');
        openBtn.href = data.deepLink;
        document.getElementById('copyCodeBtn').onclick = () => {
          if (navigator.clipboard) navigator.clipboard.writeText(data.displayCode).catch(() => {});
          approveMsg.style.color = '#137333';
          approveMsg.textContent = 'Copied ' + data.displayCode;
        };
      } catch (err) {
        approveMsg.textContent = err && err.message ? err.message : 'Authorization failed';
      }
    }

    const continueToWebBtn = document.getElementById('continueToWebBtn');
    if (continueToWebBtn) {
      continueToWebBtn.onclick = async () => {
        document.getElementById('appApproveSection').classList.add('hidden');
        dashboardSection.classList.remove('hidden');
        connectGrpcLiveStream();
        await Promise.all([loadQr(), loadStorageBreakdown()]);
      };
    }

    async function authenticate(endpoint) {
      authMsg.textContent = '';
      const identifier = document.getElementById('username').value.trim();
      const password = document.getElementById('password').value;
      const adminPasscode = document.getElementById('adminPasscode').value;
      const payload = endpoint.endsWith('/register')
        ? {
            username: identifier.includes('@') ? '' : identifier,
            email: identifier.includes('@') ? identifier : '',
            password,
            adminPasscode
          }
        : { identifier, username: identifier, password };
      const res = await fetch(endpoint, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-PocketDrive-Client': 'web'
        },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      if (!res.ok) {
        authMsg.textContent = data.error || 'Authentication failed';
        return;
      }
      sessionToken = data.token;
      document.getElementById('welcomeText').textContent = 'Signed in as ' + (data.user.displayName || data.user.username);
      if (hasAppChallenge) {
        await showAppApproval();
        return;
      }
      authSection.classList.add('hidden');
      dashboardSection.classList.remove('hidden');
      connectGrpcLiveStream();
      await Promise.all([loadQr(), loadStorageBreakdown()]);
    }

    async function loadQr() {
      if (!sessionToken) return;
      const res = await fetch('/api/v1/auth/pair-token', {
        method: 'POST',
        headers: { 'Authorization': 'Bearer ' + sessionToken }
      });
      if (!res.ok) return;
      const data = await res.json();
      document.getElementById('qrImg').src = data.qrDataUrl;
    }

    document.getElementById('loginBtn').onclick = () => authenticate('/api/v1/auth/login');
    document.getElementById('registerBtn').onclick = () => authenticate('/api/v1/auth/register');
    document.getElementById('refreshQrBtn').onclick = loadQr;
    document.getElementById('refreshAllBtn').onclick = () => Promise.all([loadQr(), loadStorageBreakdown(), fetchGrpcStatus()]);
    const grpcHeaderBadge = document.getElementById('grpcHeaderBadge');
    if (grpcHeaderBadge) grpcHeaderBadge.onclick = sendGrpcBinaryPing;
    const grpcPingBtn = document.getElementById('grpcPingBtn');
    if (grpcPingBtn) grpcPingBtn.onclick = sendGrpcBinaryPing;
    document.getElementById('logoutBtn').onclick = () => {
      const tok = sessionToken;
      if (tok) {
        fetch('/api/v1/auth/logout', { method: 'POST', headers: { 'Authorization': 'Bearer ' + tok } }).catch(() => {});
      }
      if (grpcEventSource) { try { grpcEventSource.close(); } catch {} grpcEventSource = null; }
      if (grpcPollTimer) { clearInterval(grpcPollTimer); grpcPollTimer = null; }
      sessionToken = null;
      latestBreakdown = null;
      dashboardSection.classList.add('hidden');
      document.getElementById('appApproveSection').classList.add('hidden');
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
  app.get('/auth/app', (req, res) => {
    res.redirect(302, '/' + (req.originalUrl.includes('?') ? req.originalUrl.slice(req.originalUrl.indexOf('?')) : '?mode=register'));
  });
}
