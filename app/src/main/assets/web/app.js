/**
 * TOUCHKEY WIRELESS — Laptop Keyboard & Trackpad Client Engine
 */
(function() {
  'use strict';

  // State
  let ws = null;
  let isConnected = false;
  let isAuthenticated = false;
  let pingInterval = null;
  let lastPingTime = 0;
  let reconnectTimer = null;
  let reconnectAttempts = 0;

  // Active held keys set
  const heldKeys = new Set();
  const modifiers = { ctrl: false, alt: false, shift: false, meta: false };
  let isCapsLockActive = false;

  // Trackpad tracking state
  const touchState = {
    startX: 0,
    startY: 0,
    lastX: 0,
    lastY: 0,
    startTime: 0,
    hasMoved: false,
    pointers: new Map(),
    isTwoFingerScroll: false,
    lastTapTime: 0
  };

  // User Preferences
  const prefs = {
    sensitivity: 1.0,
    acceleration: true,
    tapToClick: true,
    haptic: true,
    sound: true,
    rgbTheme: 'theme-rgb-cyan',
    layout: 'en', // 'en' or 'ar'
    mode: 'mode-combined'
  };

  // Web Audio Context for mechanical click
  let audioCtx = null;

  function initAudio() {
    if (!audioCtx && (window.AudioContext || window.webkitAudioContext)) {
      const AudioCtxClass = window.AudioContext || window.webkitAudioContext;
      audioCtx = new AudioCtxClass();
    }
  }

  function playMechanicalClick() {
    if (!prefs.sound) return;
    try {
      initAudio();
      if (!audioCtx) return;
      if (audioCtx.state === 'suspended') {
        audioCtx.resume();
      }
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.type = 'triangle';
      osc.frequency.setValueAtTime(140, audioCtx.currentTime);
      osc.frequency.exponentialRampToValueAtTime(30, audioCtx.currentTime + 0.025);

      gain.gain.setValueAtTime(0.3, audioCtx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.001, audioCtx.currentTime + 0.025);

      osc.connect(gain);
      gain.connect(audioCtx.destination);
      osc.start();
      osc.stop(audioCtx.currentTime + 0.028);
    } catch (e) {
      // Audio autoplay policy catch
    }
  }

  function triggerHaptic(duration = 15) {
    if (prefs.haptic && navigator.vibrate) {
      try { navigator.vibrate(duration); } catch (e) {}
    }
  }

  // URL query parameters
  const urlParams = new URLSearchParams(window.location.search);
  const tokenFromUrl = urlParams.get('token') || '';
  const hostFromUrl = urlParams.get('host') || window.location.hostname || '127.0.0.1';
  const wsPortFromUrl = urlParams.get('wsPort') || '8081';

  // DOM Elements
  const connBadge = document.getElementById('conn-badge');
  const pingDisplay = document.getElementById('ping-display');
  const authModal = document.getElementById('auth-modal');
  const authError = document.getElementById('auth-error');
  const connectSubmitBtn = document.getElementById('connect-submit-btn');
  const pinInputs = document.querySelectorAll('.pin-digit');
  const settingsModal = document.getElementById('settings-modal');
  const settingsBtn = document.getElementById('settings-btn');
  const closeSettingsBtn = document.getElementById('close-settings-btn');
  const saveSettingsBtn = document.getElementById('save-settings-btn');
  const langBtn = document.getElementById('lang-btn');
  const langLabel = document.getElementById('lang-label');
  const fullscreenBtn = document.getElementById('fullscreen-btn');
  const padSurface = document.getElementById('pad-surface');
  const touchIndicator = document.getElementById('touch-indicator');
  const btnLeftClick = document.getElementById('btn-left-click');
  const btnRightClick = document.getElementById('btn-right-click');

  // Establish WebSocket connection
  function connect() {
    if (ws) {
      try { ws.close(); } catch (e) {}
      ws = null;
    }

    updateConnectionStatus(false, 'Connecting...');
    const wsUrl = `ws://${hostFromUrl}:${wsPortFromUrl}`;

    try {
      ws = new WebSocket(wsUrl);
    } catch (e) {
      scheduleReconnect();
      return;
    }

    ws.onopen = function() {
      isConnected = true;
      reconnectAttempts = 0;
      updateConnectionStatus(true, 'Pairing...');

      // Attempt automatic authentication if token is in URL
      if (tokenFromUrl) {
        sendAuth('', tokenFromUrl);
      } else {
        // Show PIN modal if not paired
        showAuthModal();
      }

      startPing();
    };

    ws.onmessage = function(event) {
      try {
        const msg = JSON.parse(event.data);
        handleInboundMessage(msg);
      } catch (e) {
        console.error('Failed to parse WS message', e);
      }
    };

    ws.onclose = function() {
      handleDisconnect();
    };

    ws.onerror = function(err) {
      console.warn('WS error', err);
    };
  }

  function handleDisconnect() {
    isConnected = false;
    isAuthenticated = false;
    updateConnectionStatus(false, 'Disconnected');
    stopPing();
    releaseAllHeldKeys();
    scheduleReconnect();
  }

  function scheduleReconnect() {
    if (reconnectTimer) clearTimeout(reconnectTimer);
    const delay = Math.min(1000 * Math.pow(1.5, reconnectAttempts), 10000);
    reconnectAttempts++;
    reconnectTimer = setTimeout(() => {
      connect();
    }, delay);
  }

  function updateConnectionStatus(connected, text) {
    if (connBadge) {
      connBadge.textContent = text;
      connBadge.className = `badge ${connected ? 'connected' : 'disconnected'}`;
    }
  }

  function startPing() {
    stopPing();
    pingInterval = setInterval(() => {
      if (isConnected && ws && ws.readyState === WebSocket.OPEN) {
        lastPingTime = Date.now();
        sendRaw({ type: 'ping', timestamp: lastPingTime });
      }
    }, 3000);
  }

  function stopPing() {
    if (pingInterval) {
      clearInterval(pingInterval);
      pingInterval = null;
    }
  }

  function sendRaw(obj) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify(obj));
    }
  }

  function sendAuth(pin, token) {
    sendRaw({
      type: 'auth',
      pin: pin.trim(),
      token: token.trim(),
      clientName: navigator.userAgent.includes('Mobile') ? 'Mobile Web Client' : 'Laptop Web Client'
    });
  }

  function handleInboundMessage(msg) {
    if (msg.type === 'pong') {
      const rtt = Date.now() - (msg.timestamp || lastPingTime);
      if (pingDisplay) pingDisplay.textContent = `${rtt} ms`;
    } else if (msg.type === 'auth_response') {
      if (msg.success) {
        isAuthenticated = true;
        hideAuthModal();
        updateConnectionStatus(true, msg.deviceName || 'Connected');
      } else {
        isAuthenticated = false;
        showAuthModal(msg.message || 'Authentication failed');
      }
    }
  }

  // Auth Modal Handling
  function showAuthModal(errMsg = '') {
    if (authModal) authModal.classList.remove('hidden');
    if (authError) authError.textContent = errMsg;
    if (pinInputs.length > 0) pinInputs[0].focus();
  }

  function hideAuthModal() {
    if (authModal) authModal.classList.add('hidden');
    if (authError) authError.textContent = '';
  }

  pinInputs.forEach((input, index) => {
    input.addEventListener('input', (e) => {
      if (e.target.value.length >= 1 && index < pinInputs.length - 1) {
        pinInputs[index + 1].focus();
      }
    });
    input.addEventListener('keydown', (e) => {
      if (e.key === 'Backspace' && input.value === '' && index > 0) {
        pinInputs[index - 1].focus();
      }
    });
  });

  if (connectSubmitBtn) {
    connectSubmitBtn.addEventListener('click', () => {
      let pin = '';
      pinInputs.forEach(i => pin += i.value);
      sendAuth(pin, tokenFromUrl);
    });
  }

  // Keyboard Event Handlers
  function sendKeyDown(code, key) {
    sendRaw({
      type: 'key_down',
      code: code,
      key: key,
      modifiers: modifiers
    });
  }

  function sendKeyUp(code, key) {
    sendRaw({
      type: 'key_up',
      code: code,
      key: key,
      modifiers: modifiers
    });
  }

  function releaseAllHeldKeys() {
    heldKeys.forEach(code => {
      sendKeyUp(code, '');
    });
    heldKeys.clear();
    modifiers.ctrl = false;
    modifiers.alt = false;
    modifiers.shift = false;
    modifiers.meta = false;
    document.querySelectorAll('.key.pressed, .key.latched').forEach(el => {
      el.classList.remove('pressed', 'latched');
    });
    sendRaw({ type: 'release_all' });
  }

  // Virtual Keys Touch & Click Listeners
  const allKeys = document.querySelectorAll('.key');
  allKeys.forEach(keyEl => {
    const code = keyEl.getAttribute('data-code');
    if (!code) return;

    keyEl.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      triggerHaptic();
      playMechanicalClick();

      // Caps Lock Special Handling
      if (code === 'CapsLock') {
        isCapsLockActive = !isCapsLockActive;
        keyEl.classList.toggle('active-caps', isCapsLockActive);
        sendKeyDown(code, 'CapsLock');
        setTimeout(() => sendKeyUp(code, 'CapsLock'), 80);
        return;
      }

      // Modifiers Sticky Toggle
      if (code.startsWith('Shift')) {
        modifiers.shift = !modifiers.shift;
        keyEl.classList.toggle('latched', modifiers.shift);
        return;
      }
      if (code.startsWith('Control')) {
        modifiers.ctrl = !modifiers.ctrl;
        keyEl.classList.toggle('latched', modifiers.ctrl);
        return;
      }
      if (code.startsWith('Alt')) {
        modifiers.alt = !modifiers.alt;
        keyEl.classList.toggle('latched', modifiers.alt);
        return;
      }
      if (code.startsWith('Meta')) {
        modifiers.meta = !modifiers.meta;
        keyEl.classList.toggle('latched', modifiers.meta);
        return;
      }

      keyEl.classList.add('pressed');
      heldKeys.add(code);

      // Determine text character based on layout & shift
      const isArabic = prefs.layout === 'ar';
      let char = '';
      if (isArabic) {
        const arSpan = keyEl.querySelector('.k-ar');
        if (arSpan) char = arSpan.textContent;
      }
      if (!char) {
        const mainSpan = keyEl.querySelector('.k-main');
        const subSpan = keyEl.querySelector('.k-sub');
        if (modifiers.shift && subSpan) {
          char = subSpan.textContent;
        } else if (mainSpan) {
          char = mainSpan.textContent;
          if (!modifiers.shift && !isCapsLockActive) char = char.toLowerCase();
        }
      }

      sendKeyDown(code, char);

      // Auto-release one-time shift
      if (modifiers.shift) {
        modifiers.shift = false;
        document.querySelectorAll('.key-shift').forEach(s => s.classList.remove('latched'));
      }
    });

    const releaseKey = (e) => {
      if (code === 'CapsLock' || code.startsWith('Shift') || code.startsWith('Control') || code.startsWith('Alt') || code.startsWith('Meta')) {
        return;
      }
      if (heldKeys.has(code)) {
        keyEl.classList.remove('pressed');
        heldKeys.delete(code);
        sendKeyUp(code, '');
      }
    };

    keyEl.addEventListener('pointerup', releaseKey);
    keyEl.addEventListener('pointercancel', releaseKey);
    keyEl.addEventListener('pointerleave', releaseKey);
  });

  // Physical Keyboard Forwarding (when client has physical keyboard)
  window.addEventListener('keydown', (e) => {
    if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT')) return;
    e.preventDefault();

    modifiers.ctrl = e.ctrlKey;
    modifiers.alt = e.altKey;
    modifiers.shift = e.shiftKey;
    modifiers.meta = e.metaKey;

    const keyEl = document.querySelector(`.key[data-code="${e.code}"]`);
    if (keyEl) keyEl.classList.add('pressed');

    playMechanicalClick();
    sendKeyDown(e.code, e.key);
  });

  window.addEventListener('keyup', (e) => {
    if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT')) return;
    e.preventDefault();

    modifiers.ctrl = e.ctrlKey;
    modifiers.alt = e.altKey;
    modifiers.shift = e.shiftKey;
    modifiers.meta = e.metaKey;

    const keyEl = document.querySelector(`.key[data-code="${e.code}"]`);
    if (keyEl) keyEl.classList.remove('pressed');

    sendKeyUp(e.code, e.key);
  });

  // Prevent stuck keys on blur or tab switch
  window.addEventListener('blur', releaseAllHeldKeys);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) releaseAllHeldKeys();
  });

  // Laptop Touch Bar Buttons
  document.querySelectorAll('.tb-btn').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      triggerHaptic(20);
      playMechanicalClick();
      const action = btn.getAttribute('data-action');
      if (action) {
        sendRaw({ type: 'touchbar', action: action });
      }
    });
  });

  // Trackpad Engine
  if (padSurface) {
    padSurface.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      touchState.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

      if (touchState.pointers.size === 1) {
        touchState.startX = e.clientX;
        touchState.startY = e.clientY;
        touchState.lastX = e.clientX;
        touchState.lastY = e.clientY;
        touchState.startTime = Date.now();
        touchState.hasMoved = false;
        touchState.isTwoFingerScroll = false;

        // Visual feedback indicator
        if (touchIndicator) {
          touchIndicator.style.opacity = '1';
          touchIndicator.style.left = `${e.offsetX}px`;
          touchIndicator.style.top = `${e.offsetY}px`;
        }
      } else if (touchState.pointers.size === 2) {
        touchState.isTwoFingerScroll = true;
      }
    });

    padSurface.addEventListener('pointermove', (e) => {
      e.preventDefault();
      if (!touchState.pointers.has(e.pointerId)) return;

      const prev = touchState.pointers.get(e.pointerId);
      let dx = e.clientX - prev.x;
      let dy = e.clientY - prev.y;
      touchState.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

      if (Math.abs(dx) > 1 || Math.abs(dy) > 1) {
        touchState.hasMoved = true;
      }

      if (touchIndicator && touchState.pointers.size === 1) {
        touchIndicator.style.left = `${e.offsetX}px`;
        touchIndicator.style.top = `${e.offsetY}px`;
      }

      if (touchState.pointers.size === 1) {
        // Pointer Movement
        let speedMultiplier = prefs.sensitivity;
        if (prefs.acceleration) {
          const velocity = Math.hypot(dx, dy);
          if (velocity > 15) speedMultiplier *= 1.4;
          else if (velocity > 8) speedMultiplier *= 1.2;
        }

        sendRaw({
          type: 'mouse_move',
          dx: dx * speedMultiplier,
          dy: dy * speedMultiplier,
          pointers: 1
        });
      } else if (touchState.pointers.size === 2) {
        // Two-Finger Scrolling
        sendRaw({
          type: 'mouse_scroll',
          dx: dx * 1.5,
          dy: dy * 1.5
        });
      }
    });

    const handlePointerUp = (e) => {
      e.preventDefault();
      const numPointersBefore = touchState.pointers.size;
      touchState.pointers.delete(e.pointerId);

      if (touchIndicator) {
        touchIndicator.style.opacity = '0';
      }

      const elapsed = Date.now() - touchState.startTime;

      // Tap to click detection
      if (!touchState.hasMoved && elapsed < 280) {
        if (numPointersBefore === 1 && prefs.tapToClick) {
          const now = Date.now();
          if (now - touchState.lastTapTime < 320) {
            // Double click
            triggerHaptic(25);
            sendRaw({ type: 'mouse_click', button: 'left', action: 'double' });
            touchState.lastTapTime = 0;
          } else {
            // Single tap left-click
            triggerHaptic(15);
            sendRaw({ type: 'mouse_click', button: 'left', action: 'click' });
            touchState.lastTapTime = now;
          }
        } else if (numPointersBefore === 2) {
          // Two-finger tap right-click
          triggerHaptic(25);
          sendRaw({ type: 'mouse_click', button: 'right', action: 'click' });
        }
      }
    };

    padSurface.addEventListener('pointerup', handlePointerUp);
    padSurface.addEventListener('pointercancel', handlePointerUp);
  }

  // Physical Trackpad Buttons
  if (btnLeftClick) {
    btnLeftClick.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      triggerHaptic(20);
      playMechanicalClick();
      sendRaw({ type: 'mouse_click', button: 'left', action: 'down' });
    });
    btnLeftClick.addEventListener('pointerup', (e) => {
      e.preventDefault();
      sendRaw({ type: 'mouse_click', button: 'left', action: 'up' });
    });
  }

  if (btnRightClick) {
    btnRightClick.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      triggerHaptic(20);
      playMechanicalClick();
      sendRaw({ type: 'mouse_click', button: 'right', action: 'down' });
    });
    btnRightClick.addEventListener('pointerup', (e) => {
      e.preventDefault();
      sendRaw({ type: 'mouse_click', button: 'right', action: 'up' });
    });
  }

  // Language Layout Toggle (English / Arabic)
  if (langBtn) {
    langBtn.addEventListener('click', () => {
      prefs.layout = prefs.layout === 'en' ? 'ar' : 'en';
      document.body.classList.toggle('layout-ar', prefs.layout === 'ar');
      document.body.classList.toggle('layout-en', prefs.layout === 'en');
      langLabel.textContent = prefs.layout.toUpperCase();
      triggerHaptic(20);
    });
  }

  // Mode Selector (Combined / Keyboard / Trackpad)
  document.querySelectorAll('.mode-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.mode-btn').forEach(b => b.classList.remove('active'));
      btn.classList.add('active');
      const mode = btn.getAttribute('data-mode');
      document.body.classList.remove('mode-combined', 'mode-keyboard', 'mode-trackpad');
      document.body.classList.add(mode);
      prefs.mode = mode;
      triggerHaptic(15);
    });
  });

  // Fullscreen Toggle
  if (fullscreenBtn) {
    fullscreenBtn.addEventListener('click', () => {
      if (!document.fullscreenElement) {
        document.documentElement.requestFullscreen().catch(() => {});
      } else {
        document.exitFullscreen().catch(() => {});
      }
    });
  }

  // Settings Modal Handlers
  if (settingsBtn) {
    settingsBtn.addEventListener('click', () => {
      if (settingsModal) settingsModal.classList.remove('hidden');
    });
  }

  if (closeSettingsBtn) {
    closeSettingsBtn.addEventListener('click', () => {
      if (settingsModal) settingsModal.classList.add('hidden');
    });
  }

  if (saveSettingsBtn) {
    saveSettingsBtn.addEventListener('click', () => {
      if (settingsModal) settingsModal.classList.add('hidden');
    });
  }

  const sensitivitySlider = document.getElementById('sensitivity-slider');
  const sensitivityVal = document.getElementById('sensitivity-val');
  if (sensitivitySlider) {
    sensitivitySlider.addEventListener('input', (e) => {
      prefs.sensitivity = parseFloat(e.target.value);
      if (sensitivityVal) sensitivityVal.textContent = `${prefs.sensitivity.toFixed(1)}x`;
    });
  }

  const accelToggle = document.getElementById('accel-toggle');
  if (accelToggle) {
    accelToggle.addEventListener('change', (e) => {
      prefs.acceleration = e.target.checked;
    });
  }

  const tapClickToggle = document.getElementById('tap-click-toggle');
  if (tapClickToggle) {
    tapClickToggle.addEventListener('change', (e) => {
      prefs.tapToClick = e.target.checked;
    });
  }

  const hapticToggle = document.getElementById('haptic-toggle');
  if (hapticToggle) {
    hapticToggle.addEventListener('change', (e) => {
      prefs.haptic = e.target.checked;
    });
  }

  const soundToggle = document.getElementById('sound-toggle');
  if (soundToggle) {
    soundToggle.addEventListener('change', (e) => {
      prefs.sound = e.target.checked;
    });
  }

  const rgbSelect = document.getElementById('rgb-theme-select');
  if (rgbSelect) {
    rgbSelect.addEventListener('change', (e) => {
      document.body.classList.remove('theme-rgb-cyan', 'theme-rgb-purple', 'theme-rgb-emerald', 'theme-rgb-amber', 'theme-dark-minimal');
      document.body.classList.add(e.target.value);
      prefs.rgbTheme = e.target.value;
    });
  }

  // Start connection
  connect();

})();
