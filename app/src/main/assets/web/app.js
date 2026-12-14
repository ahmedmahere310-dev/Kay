/**
 * TOUCHKEY WIRELESS — 3D Mechanical RGB Keyboard, Sound Engine,
 * Glowing Website Shortcuts & Independent Side Browser
 */
(function() {
  'use strict';

  const STORAGE_PREFS_KEY = 'touchkey_prefs_v2';
  const STORAGE_SHORTCUTS_KEY = 'touchkey_shortcuts_v1';

  // Connection State
  let ws = null;
  let isConnected = false;
  let isAuthenticated = false;
  let pingInterval = null;
  let lastPingTime = 0;
  let reconnectTimer = null;
  let reconnectAttempts = 0;
  let knownHostVersion = null;

  // Held keys & modifiers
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
    soundProfile: 'mx-blue',
    soundVolume: 0.75,
    lightMode: 'light-aura',
    rgbTheme: 'theme-rgb-cyan',
    brightness: 0.9,
    layout: 'en',
    mode: 'mode-combined'
  };

  function loadSavedPrefs() {
    try {
      const raw = localStorage.getItem(STORAGE_PREFS_KEY);
      if (raw) Object.assign(prefs, JSON.parse(raw));
    } catch (_) {}
  }

  function savePrefs() {
    try {
      localStorage.setItem(STORAGE_PREFS_KEY, JSON.stringify(prefs));
    } catch (_) {}
  }

  // =========================================================
  // MECHANICAL SWITCH AUDIO SYNTHESIZER (Web Audio API)
  // =========================================================
  let audioCtx = null;
  let noiseBuffer = null;

  function initAudio() {
    if (!audioCtx && (window.AudioContext || window.webkitAudioContext)) {
      const AudioCtxClass = window.AudioContext || window.webkitAudioContext;
      audioCtx = new AudioCtxClass();
    }
    if (audioCtx && audioCtx.state === 'suspended') {
      audioCtx.resume().catch(() => {});
    }
    if (audioCtx && !noiseBuffer) {
      const length = Math.floor(audioCtx.sampleRate * 0.08);
      noiseBuffer = audioCtx.createBuffer(1, length, audioCtx.sampleRate);
      const data = noiseBuffer.getChannelData(0);
      for (let i = 0; i < length; i++) {
        data[i] = (Math.random() * 2 - 1) * Math.exp(-i / (audioCtx.sampleRate * 0.015));
      }
    }
  }

  function isLargeStabilizedKey(code) {
    return code === 'Space' || code === 'Enter' || code === 'Backspace' ||
      code === 'ShiftLeft' || code === 'ShiftRight' || code === 'CapsLock';
  }

  function playNoiseBurst(freq, q, duration, gainAmount, delay = 0) {
    if (!audioCtx || !noiseBuffer) return;
    const now = audioCtx.currentTime + delay;
    const src = audioCtx.createBufferSource();
    src.buffer = noiseBuffer;

    const filter = audioCtx.createBiquadFilter();
    filter.type = 'bandpass';
    filter.frequency.setValueAtTime(freq, now);
    filter.Q.setValueAtTime(q, now);

    const gain = audioCtx.createGain();
    gain.gain.setValueAtTime(0.0001, now);
    gain.gain.exponentialRampToValueAtTime(Math.max(0.001, gainAmount), now + 0.002);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + duration);

    src.connect(filter);
    filter.connect(gain);
    gain.connect(audioCtx.destination);
    src.start(now);
    src.stop(now + duration + 0.01);
  }

  function playToneThock(startFreq, endFreq, duration, gainAmount, type = 'triangle', delay = 0) {
    if (!audioCtx) return;
    const now = audioCtx.currentTime + delay;
    const osc = audioCtx.createOscillator();
    const gain = audioCtx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(startFreq, now);
    osc.frequency.exponentialRampToValueAtTime(Math.max(20, endFreq), now + duration);

    gain.gain.setValueAtTime(Math.max(0.001, gainAmount), now);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + duration);

    osc.connect(gain);
    gain.connect(audioCtx.destination);
    osc.start(now);
    osc.stop(now + duration + 0.008);
  }

  function playMechanicalClick(code = '') {
    if (!prefs.sound) return;
    try {
      initAudio();
      if (!audioCtx) return;

      const vol = prefs.soundVolume || 0.75;
      const pitchJitter = 0.94 + Math.random() * 0.12;
      const large = isLargeStabilizedKey(code);
      const depthFactor = large ? 0.78 : 1.0;

      switch (prefs.soundProfile) {
        case 'mx-blue':
          // Crisp click-jacket snap + bottom-out clack
          playNoiseBurst(3400 * pitchJitter, 2.2, 0.018, 0.42 * vol);
          playToneThock(2200 * pitchJitter * depthFactor, 480, 0.014, 0.22 * vol, 'square');
          playToneThock(210 * pitchJitter * depthFactor, 65, 0.032, 0.34 * vol, 'triangle', 0.004);
          break;

        case 'mx-brown':
          // Warm tactile bump + damped housing thock
          playNoiseBurst(1900 * pitchJitter, 1.5, 0.016, 0.24 * vol);
          playToneThock(185 * pitchJitter * depthFactor, 58, 0.035, 0.38 * vol, 'triangle');
          break;

        case 'creamy-thock':
          // Deep PBT creamy bottom-out pop
          playNoiseBurst(1100 * pitchJitter, 1.2, 0.022, 0.22 * vol);
          playToneThock(155 * pitchJitter * depthFactor, 42, 0.045, 0.52 * vol, 'sine');
          playToneThock(340 * pitchJitter * depthFactor, 110, 0.022, 0.24 * vol, 'triangle');
          break;

        case 'typewriter':
          // Metallic hammer strike + Return bell on Enter
          playNoiseBurst(4200 * pitchJitter, 3.0, 0.022, 0.45 * vol);
          playToneThock(950 * pitchJitter, 180, 0.028, 0.32 * vol, 'sawtooth');
          if (code === 'Enter') {
            playToneThock(2650, 2630, 0.24, 0.22 * vol, 'sine', 0.01);
          }
          break;

        case 'silent':
          // Soft damped tactile thump
          playNoiseBurst(900 * pitchJitter, 1.0, 0.012, 0.10 * vol);
          playToneThock(120 * pitchJitter * depthFactor, 48, 0.024, 0.18 * vol, 'sine');
          break;
      }
    } catch (_) {}
  }

  function playMechanicalRelease(code = '') {
    if (!prefs.sound || prefs.soundProfile === 'silent') return;
    try {
      initAudio();
      if (!audioCtx) return;
      const vol = (prefs.soundVolume || 0.75) * 0.32;
      const pitchJitter = 0.96 + Math.random() * 0.08;
      const large = isLargeStabilizedKey(code);
      const base = prefs.soundProfile === 'creamy-thock' ? 1250 : 2500;
      playNoiseBurst(base * pitchJitter * (large ? 0.85 : 1.0), 1.8, 0.012, 0.18 * vol);
    } catch (_) {}
  }

  function triggerHaptic(duration = 15) {
    if (prefs.haptic && navigator.vibrate) {
      try { navigator.vibrate(duration); } catch (_) {}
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
  const kbLangKey = document.getElementById('kb-lang-key');
  const fullscreenBtn = document.getElementById('fullscreen-btn');
  const lightCycleBtn = document.getElementById('light-cycle-btn');
  const lightModeLabel = document.getElementById('light-mode-label');
  const padSurface = document.getElementById('pad-surface');
  const touchIndicator = document.getElementById('touch-indicator');
  const btnLeftClick = document.getElementById('btn-left-click');
  const btnRightClick = document.getElementById('btn-right-click');

  // Shortcuts & Side Browser Elements
  const shortcutsListEl = document.getElementById('shortcuts-list');
  const addShortcutBtn = document.getElementById('add-shortcut-btn');
  const editShortcutsBtn = document.getElementById('edit-shortcuts-btn');
  const shortcutModal = document.getElementById('shortcut-modal');
  const shortcutModalTitle = document.getElementById('shortcut-modal-title');
  const closeShortcutModalBtn = document.getElementById('close-shortcut-modal-btn');
  const scNameInput = document.getElementById('sc-name-input');
  const scUrlInput = document.getElementById('sc-url-input');
  const scIconInput = document.getElementById('sc-icon-input');
  const scGlowSelect = document.getElementById('sc-glow-select');
  const saveShortcutBtn = document.getElementById('save-shortcut-btn');
  const deleteShortcutBtn = document.getElementById('delete-shortcut-btn');

  const webPane = document.getElementById('web-pane');
  const webPaneToggleBtn = document.getElementById('web-pane-toggle-btn');
  const webBackBtn = document.getElementById('web-back-btn');
  const webReloadBtn = document.getElementById('web-reload-btn');
  const webUrlInput = document.getElementById('web-url-input');
  const webGoBtn = document.getElementById('web-go-btn');
  const webProxyBtn = document.getElementById('web-proxy-btn');
  const webResizeBtn = document.getElementById('web-resize-btn');
  const webExternalBtn = document.getElementById('web-external-btn');
  const webHostBtn = document.getElementById('web-host-btn');
  const webCloseBtn = document.getElementById('web-close-btn');
  const webStatusText = document.getElementById('web-status-text');
  const webIframe = document.getElementById('web-iframe');

  // =========================================================
  // AUTO-UPDATE SYNC CHECK (/api/status)
  // =========================================================
  async function checkHostUpdateVersion() {
    try {
      const resp = await fetch('/api/status', { cache: 'no-store' });
      if (!resp.ok) return;
      const data = await resp.json();
      if (data && data.version) {
        if (knownHostVersion === null) {
          knownHostVersion = String(data.version);
        } else if (knownHostVersion !== String(data.version)) {
          // Host app was updated & restarted -> auto-reload browser UI cleanly!
          window.location.reload();
        }
      }
    } catch (_) {}
  }

  // =========================================================
  // WEBSOCKET CONNECTION
  // =========================================================
  function connect() {
    if (ws) {
      try { ws.close(); } catch (_) {}
      ws = null;
    }

    updateConnectionStatus(false, 'Connecting...');
    const wsUrl = `ws://${hostFromUrl}:${wsPortFromUrl}`;

    try {
      ws = new WebSocket(wsUrl);
    } catch (_) {
      scheduleReconnect();
      return;
    }

    ws.onopen = function() {
      isConnected = true;
      reconnectAttempts = 0;
      updateConnectionStatus(true, 'Pairing...');
      checkHostUpdateVersion();

      if (tokenFromUrl) {
        sendAuth('', tokenFromUrl);
      } else {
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

    ws.onclose = handleDisconnect;
    ws.onerror = function() {};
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
    reconnectTimer = setTimeout(connect, delay);
  }

  function updateConnectionStatus(connected, text) {
    if (connBadge) {
      connBadge.textContent = text;
      connBadge.className = `badge ${connected ? 'connected' : 'disconnected'}`;
    }
  }

  let pingTickCount = 0;
  function startPing() {
    stopPing();
    pingTickCount = 0;
    pingInterval = setInterval(() => {
      if (isConnected && ws && ws.readyState === WebSocket.OPEN) {
        lastPingTime = Date.now();
        sendRaw({ type: 'ping', timestamp: lastPingTime });
        pingTickCount++;
        if (pingTickCount % 4 === 0) {
          checkHostUpdateVersion();
        }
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
      clientName: navigator.userAgent.includes('Mobile') ? 'Mobile Web Client' : 'Tablet Web Client'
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

  // =========================================================
  // 3D KEYBOARD, BILINGUAL (EN/AR) & RGB LIGHTING ENGINE
  // =========================================================
  const SPECIAL_KEY_MAP = {
    Space: ' ',
    Escape: 'Escape',
    Tab: 'Tab',
    Backspace: 'Backspace',
    Enter: 'Enter',
    Delete: 'Delete',
    Insert: 'Insert',
    Home: 'Home',
    End: 'End',
    PageUp: 'PageUp',
    PageDown: 'PageDown',
    ArrowUp: 'ArrowUp',
    ArrowDown: 'ArrowDown',
    ArrowLeft: 'ArrowLeft',
    ArrowRight: 'ArrowRight',
    PrintScreen: 'PrintScreen',
    ContextMenu: 'ContextMenu'
  };

  const ARABIC_BASE_MAP = {
    Backquote: 'ذ',
    Digit1: '1', Digit2: '2', Digit3: '3', Digit4: '4', Digit5: '5',
    Digit6: '6', Digit7: '7', Digit8: '8', Digit9: '9', Digit0: '0',
    Minus: '-', Equal: '=',
    KeyQ: 'ض', KeyW: 'ص', KeyE: 'ث', KeyR: 'ق', KeyT: 'ف',
    KeyY: 'غ', KeyU: 'ع', KeyI: 'ه', KeyO: 'خ', KeyP: 'ح',
    BracketLeft: 'ج', BracketRight: 'د', Backslash: '\\',
    KeyA: 'ش', KeyS: 'س', KeyD: 'ي', KeyF: 'ب', KeyG: 'ل',
    KeyH: 'ا', KeyJ: 'ت', KeyK: 'ن', KeyL: 'م',
    Semicolon: 'ك', Quote: 'ط',
    KeyZ: 'ئ', KeyX: 'ء', KeyC: 'ؤ', KeyV: 'ر', KeyB: 'لا',
    KeyN: 'ى', KeyM: 'ة', Comma: 'و', Period: 'ز', Slash: 'ظ'
  };

  const ARABIC_SHIFT_MAP = {
    Backquote: 'ّ',
    Digit1: '!', Digit2: '@', Digit3: '#', Digit4: '$', Digit5: '%',
    Digit6: '^', Digit7: '&', Digit8: '*', Digit9: ')', Digit0: '(',
    Minus: '_', Equal: '+',
    KeyQ: 'َ', KeyW: 'ً', KeyE: 'ُ', KeyR: 'ٌ', KeyT: 'لإ',
    KeyY: 'إ', KeyU: '‘', KeyI: '÷', KeyO: '×', KeyP: '؛',
    BracketLeft: '<', BracketRight: '>', Backslash: '|',
    KeyA: 'ِ', KeyS: 'ٍ', KeyD: ']', KeyF: '[', KeyG: 'لأ',
    KeyH: 'أ', KeyJ: 'ـ', KeyK: '،', KeyL: '/',
    Semicolon: ':', Quote: '"',
    KeyZ: '~', KeyX: 'ْ', KeyC: '}', KeyV: '{', KeyB: 'لآ',
    KeyN: 'آ', KeyM: '’', Comma: ',', Period: '.', Slash: '؟'
  };

  function toggleKeyboardLanguage() {
    prefs.layout = prefs.layout === 'en' ? 'ar' : 'en';
    applyVisualPrefs();
    savePrefs();
    triggerHaptic(22);
    playMechanicalClick('Tab');
  }

  function clearLatchedModifiers() {
    modifiers.ctrl = false;
    modifiers.alt = false;
    modifiers.shift = false;
    modifiers.meta = false;
    document.querySelectorAll('.key.latched').forEach(el => el.classList.remove('latched'));
  }

  function sendKeyDown(code, key) {
    sendRaw({ type: 'key_down', code: code, key: key, modifiers: modifiers });
  }

  function sendKeyUp(code, key) {
    sendRaw({ type: 'key_up', code: code, key: key, modifiers: modifiers });
  }

  function releaseAllHeldKeys() {
    heldKeys.forEach(code => sendKeyUp(code, ''));
    heldKeys.clear();
    clearLatchedModifiers();
    document.querySelectorAll('.key.pressed').forEach(el => {
      el.classList.remove('pressed');
    });
    sendRaw({ type: 'release_all' });
  }

  function triggerKeyAura(keyEl) {
    if (!keyEl || prefs.lightMode === 'light-off') return;
    keyEl.classList.remove('aura-flash');
    void keyEl.offsetWidth;
    keyEl.classList.add('aura-flash');
    setTimeout(() => keyEl.classList.remove('aura-flash'), 170);
  }

  // Assign per-key index for Rainbow RGB Wave + Bind Key Events
  const allKeys = document.querySelectorAll('.key');
  allKeys.forEach((keyEl, idx) => {
    keyEl.style.setProperty('--key-idx', String(idx));

    // Dedicated bilingual language switch key on the keyboard itself
    if (keyEl.id === 'kb-lang-key') {
      keyEl.addEventListener('pointerdown', (e) => {
        e.preventDefault();
        keyEl.classList.add('pressed');
        triggerKeyAura(keyEl);
        toggleKeyboardLanguage();
      });
      const releaseLang = () => keyEl.classList.remove('pressed');
      keyEl.addEventListener('pointerup', releaseLang);
      keyEl.addEventListener('pointercancel', releaseLang);
      keyEl.addEventListener('pointerleave', releaseLang);
      return;
    }

    const code = keyEl.getAttribute('data-code');
    if (!code) return;

    keyEl.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      triggerHaptic();
      playMechanicalClick(code);
      triggerKeyAura(keyEl);

      // Caps Lock
      if (code === 'CapsLock') {
        isCapsLockActive = !isCapsLockActive;
        keyEl.classList.toggle('active-caps', isCapsLockActive);
        sendKeyDown(code, 'CapsLock');
        setTimeout(() => sendKeyUp(code, 'CapsLock'), 80);
        return;
      }

      // Sticky Modifiers + Alt+Shift Language Switch + Win double-tap
      if (code.startsWith('Shift')) {
        if (modifiers.alt) {
          clearLatchedModifiers();
          toggleKeyboardLanguage();
          sendRaw({ type: 'key_down', code: 'ShiftLeft', key: 'Shift', modifiers: { ctrl: false, alt: true, shift: true, meta: false } });
          setTimeout(() => sendRaw({ type: 'key_up', code: 'ShiftLeft', key: 'Shift', modifiers: { ctrl: false, alt: false, shift: false, meta: false } }), 60);
          return;
        }
        modifiers.shift = !modifiers.shift;
        document.querySelectorAll('.key[data-code^="Shift"]').forEach(el => el.classList.toggle('latched', modifiers.shift));
        return;
      }
      if (code.startsWith('Control')) {
        modifiers.ctrl = !modifiers.ctrl;
        document.querySelectorAll('.key[data-code^="Control"]').forEach(el => el.classList.toggle('latched', modifiers.ctrl));
        return;
      }
      if (code.startsWith('Alt')) {
        if (modifiers.shift) {
          clearLatchedModifiers();
          toggleKeyboardLanguage();
          sendRaw({ type: 'key_down', code: 'AltLeft', key: 'Alt', modifiers: { ctrl: false, alt: true, shift: true, meta: false } });
          setTimeout(() => sendRaw({ type: 'key_up', code: 'AltLeft', key: 'Alt', modifiers: { ctrl: false, alt: false, shift: false, meta: false } }), 60);
          return;
        }
        modifiers.alt = !modifiers.alt;
        document.querySelectorAll('.key[data-code^="Alt"]').forEach(el => el.classList.toggle('latched', modifiers.alt));
        return;
      }
      if (code.startsWith('Meta')) {
        if (modifiers.meta) {
          // Second tap on Win key -> trigger standalone Win/Start tap and unlatch
          clearLatchedModifiers();
          sendKeyDown('MetaLeft', 'Meta');
          setTimeout(() => sendKeyUp('MetaLeft', 'Meta'), 70);
          return;
        }
        modifiers.meta = true;
        keyEl.classList.add('latched');
        return;
      }

      // Ctrl+Space or Win+Space switches language quickly
      if (code === 'Space' && (modifiers.ctrl || modifiers.meta)) {
        clearLatchedModifiers();
        toggleKeyboardLanguage();
        return;
      }

      keyEl.classList.add('pressed');
      heldKeys.add(code);

      let char = '';
      if (code in SPECIAL_KEY_MAP) {
        char = SPECIAL_KEY_MAP[code];
      } else if (code.startsWith('F') && /^F\d+$/.test(code)) {
        char = code;
      } else if (prefs.layout === 'ar') {
        if (modifiers.shift && code in ARABIC_SHIFT_MAP) {
          char = ARABIC_SHIFT_MAP[code];
        } else if (code in ARABIC_BASE_MAP) {
          char = ARABIC_BASE_MAP[code];
        }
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

      // Clear one-shot latched modifiers after sending the combo/key
      if (modifiers.shift || modifiers.ctrl || modifiers.alt || modifiers.meta) {
        setTimeout(clearLatchedModifiers, 20);
      }
    });

    const releaseKey = () => {
      if (code === 'CapsLock' || code.startsWith('Shift') || code.startsWith('Control') || code.startsWith('Alt') || code.startsWith('Meta')) {
        return;
      }
      if (heldKeys.has(code)) {
        keyEl.classList.remove('pressed');
        heldKeys.delete(code);
        playMechanicalRelease(code);
        sendKeyUp(code, SPECIAL_KEY_MAP[code] || '');
      }
    };

    keyEl.addEventListener('pointerup', releaseKey);
    keyEl.addEventListener('pointercancel', releaseKey);
    keyEl.addEventListener('pointerleave', releaseKey);
  });

  // Physical Keyboard Forwarding (skip when typing inside URL/shortcut/auth inputs!)
  function isInputFocused(target) {
    if (!target) return false;
    const tag = target.tagName;
    return tag === 'INPUT' || tag === 'SELECT' || tag === 'TEXTAREA';
  }

  window.addEventListener('keydown', (e) => {
    if (isInputFocused(e.target)) return;
    e.preventDefault();

    modifiers.ctrl = e.ctrlKey;
    modifiers.alt = e.altKey;
    modifiers.shift = e.shiftKey;
    modifiers.meta = e.metaKey;

    if ((e.altKey && (e.key === 'Shift' || e.code.startsWith('Shift'))) ||
        (e.shiftKey && (e.key === 'Alt' || e.code.startsWith('Alt'))) ||
        (e.ctrlKey && e.code === 'Space')) {
      toggleKeyboardLanguage();
    }

    const keyEl = document.querySelector(`.key[data-code="${e.code}"]`);
    if (keyEl) {
      keyEl.classList.add('pressed');
      triggerKeyAura(keyEl);
    }

    playMechanicalClick(e.code);
    sendKeyDown(e.code, e.key);
  });

  window.addEventListener('keyup', (e) => {
    if (isInputFocused(e.target)) return;
    e.preventDefault();

    modifiers.ctrl = e.ctrlKey;
    modifiers.alt = e.altKey;
    modifiers.shift = e.shiftKey;
    modifiers.meta = e.metaKey;

    const keyEl = document.querySelector(`.key[data-code="${e.code}"]`);
    if (keyEl) keyEl.classList.remove('pressed');

    playMechanicalRelease(e.code);
    sendKeyUp(e.code, e.key);
  });

  window.addEventListener('blur', releaseAllHeldKeys);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) releaseAllHeldKeys();
  });

  // Laptop Touch Bar Buttons
  document.querySelectorAll('.tb-btn').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      triggerHaptic(20);
      playMechanicalClick('Tab');
      const action = btn.getAttribute('data-action');
      if (action) sendRaw({ type: 'touchbar', action: action });
    });
  });

  // =========================================================
  // TRACKPAD ENGINE
  // =========================================================
  let scrollAccumDx = 0;
  let scrollAccumDy = 0;
  let lastScrollSentAt = 0;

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

        if (touchIndicator) {
          touchIndicator.style.opacity = '1';
          touchIndicator.style.left = `${e.offsetX}px`;
          touchIndicator.style.top = `${e.offsetY}px`;
        }
      } else if (touchState.pointers.size === 2) {
        touchState.isTwoFingerScroll = true;
        scrollAccumDx = 0;
        scrollAccumDy = 0;
      }
    });

    padSurface.addEventListener('pointermove', (e) => {
      e.preventDefault();
      if (!touchState.pointers.has(e.pointerId)) return;

      const prev = touchState.pointers.get(e.pointerId);
      const dx = e.clientX - prev.x;
      const dy = e.clientY - prev.y;
      touchState.pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });

      if (!touchState.hasMoved) {
        const totalDist = Math.hypot(e.clientX - touchState.startX, e.clientY - touchState.startY);
        if (totalDist > 7) {
          touchState.hasMoved = true;
        } else {
          // Ignore micro-jitter while tapping so clicks don't drift off-target
          return;
        }
      }

      if (touchIndicator && touchState.pointers.size === 1) {
        touchIndicator.style.left = `${e.offsetX}px`;
        touchIndicator.style.top = `${e.offsetY}px`;
      }

      if (touchState.pointers.size === 1 && !touchState.isTwoFingerScroll) {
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
        scrollAccumDx += dx * 1.5;
        scrollAccumDy += dy * 1.5;
        const now = Date.now();
        if (now - lastScrollSentAt >= 90) {
          sendRaw({ type: 'mouse_scroll', dx: scrollAccumDx, dy: scrollAccumDy });
          scrollAccumDx = 0;
          scrollAccumDy = 0;
          lastScrollSentAt = now;
        }
      }
    });

    const handlePointerUp = (e) => {
      e.preventDefault();
      const numPointersBefore = touchState.pointers.size;
      touchState.pointers.delete(e.pointerId);

      if (touchIndicator) touchIndicator.style.opacity = '0';

      if (touchState.isTwoFingerScroll && (Math.abs(scrollAccumDx) > 2 || Math.abs(scrollAccumDy) > 2)) {
        sendRaw({ type: 'mouse_scroll', dx: scrollAccumDx, dy: scrollAccumDy });
        scrollAccumDx = 0;
        scrollAccumDy = 0;
      }

      const elapsed = Date.now() - touchState.startTime;
      if (!touchState.hasMoved && elapsed < 300) {
        if (numPointersBefore === 1 && !touchState.isTwoFingerScroll && prefs.tapToClick) {
          const now = Date.now();
          if (now - touchState.lastTapTime < 320) {
            triggerHaptic(25);
            sendRaw({ type: 'mouse_click', button: 'left', action: 'double' });
            touchState.lastTapTime = 0;
          } else {
            triggerHaptic(15);
            sendRaw({ type: 'mouse_click', button: 'left', action: 'click' });
            touchState.lastTapTime = now;
          }
        } else if (numPointersBefore === 2) {
          triggerHaptic(25);
          sendRaw({ type: 'mouse_click', button: 'right', action: 'click' });
        }
      }

      if (touchState.pointers.size === 0) {
        touchState.isTwoFingerScroll = false;
      }
    };

    padSurface.addEventListener('pointerup', handlePointerUp);
    padSurface.addEventListener('pointercancel', handlePointerUp);
  }

  if (btnLeftClick) {
    let leftPressed = false;
    btnLeftClick.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      leftPressed = true;
      btnLeftClick.classList.add('holding');
      triggerHaptic(20);
      playMechanicalClick('Space');
      sendRaw({ type: 'mouse_click', button: 'left', action: 'down' });
    });
    const releaseLeft = (e) => {
      e.preventDefault();
      if (!leftPressed) return;
      leftPressed = false;
      btnLeftClick.classList.remove('holding');
      sendRaw({ type: 'mouse_click', button: 'left', action: 'up' });
    };
    btnLeftClick.addEventListener('pointerup', releaseLeft);
    btnLeftClick.addEventListener('pointercancel', releaseLeft);
  }

  if (btnRightClick) {
    let rightPressed = false;
    btnRightClick.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      rightPressed = true;
      btnRightClick.classList.add('holding');
      triggerHaptic(20);
      playMechanicalClick('Space');
      sendRaw({ type: 'mouse_click', button: 'right', action: 'down' });
    });
    const releaseRight = (e) => {
      e.preventDefault();
      if (!rightPressed) return;
      rightPressed = false;
      btnRightClick.classList.remove('holding');
      sendRaw({ type: 'mouse_click', button: 'right', action: 'up' });
    };
    btnRightClick.addEventListener('pointerup', releaseRight);
    btnRightClick.addEventListener('pointercancel', releaseRight);
  }

  // =========================================================
  // GLOWING WEBSITE SHORTCUTS DOCK (Separate from Side Browser)
  // =========================================================
  const DEFAULT_SHORTCUTS = [
    { id: 'sc_yt', name: 'YouTube', url: 'https://www.youtube.com', icon: '', glow: '#ff3b5c' },
    { id: 'sc_google', name: 'Google', url: 'https://www.google.com', icon: '', glow: '#4deeea' },
    { id: 'sc_wiki', name: 'Wikipedia', url: 'https://en.m.wikipedia.org', icon: '', glow: '#38bdf8' },
    { id: 'sc_ddg', name: 'DuckDuckGo', url: 'https://duckduckgo.com', icon: '', glow: '#ff9f1c' },
    { id: 'sc_gpt', name: 'ChatGPT', url: 'https://chatgpt.com', icon: '', glow: '#10b981' },
    { id: 'sc_gh', name: 'GitHub', url: 'https://github.com', icon: '', glow: '#b026ff' }
  ];

  let shortcuts = [];
  let isEditingShortcuts = false;
  let editingShortcutId = null;

  function loadShortcuts() {
    try {
      const raw = localStorage.getItem(STORAGE_SHORTCUTS_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed) && parsed.length > 0) {
          shortcuts = parsed;
          return;
        }
      }
    } catch (_) {}
    shortcuts = DEFAULT_SHORTCUTS.slice();
  }

  function saveShortcuts() {
    try {
      localStorage.setItem(STORAGE_SHORTCUTS_KEY, JSON.stringify(shortcuts));
    } catch (_) {}
  }

  function resolveFaviconUrl(siteUrl) {
    try {
      const u = new URL(normalizeUrlInput(siteUrl));
      return `https://www.google.com/s2/favicons?sz=64&domain_url=${encodeURIComponent(u.origin)}`;
    } catch (_) {
      return '';
    }
  }

  function isImageUrl(str) {
    return /^https?:\/\//i.test(str) || str.startsWith('data:image/') || str.startsWith('/');
  }

  function renderShortcuts() {
    if (!shortcutsListEl) return;
    shortcutsListEl.innerHTML = '';

    shortcuts.forEach((sc) => {
      const btn = document.createElement('button');
      btn.className = 'shortcut-btn';
      btn.style.setProperty('--sc-glow', sc.glow || '#4deeea');
      btn.title = `${sc.name} (${sc.url})`;

      const iconWrap = document.createElement('span');
      iconWrap.className = 'shortcut-icon-wrap';

      const customIcon = (sc.icon || '').trim();
      if (customIcon && !isImageUrl(customIcon)) {
        const emojiSpan = document.createElement('span');
        emojiSpan.className = 'shortcut-fallback-badge';
        emojiSpan.textContent = customIcon.slice(0, 2);
        iconWrap.appendChild(emojiSpan);
      } else {
        const imgUrl = customIcon && isImageUrl(customIcon) ? customIcon : resolveFaviconUrl(sc.url);
        const img = document.createElement('img');
        img.className = 'shortcut-icon-img';
        img.alt = sc.name;
        img.src = imgUrl;

        const fallback = document.createElement('span');
        fallback.className = 'shortcut-fallback-badge';
        fallback.textContent = (sc.name || '?').trim().charAt(0).toUpperCase();
        fallback.style.display = 'none';

        img.onerror = () => {
          img.style.display = 'none';
          fallback.style.display = 'inline';
        };
        iconWrap.appendChild(img);
        iconWrap.appendChild(fallback);
      }

      const titleSpan = document.createElement('span');
      titleSpan.className = 'shortcut-title';
      titleSpan.textContent = sc.name;

      const editBadge = document.createElement('span');
      editBadge.className = 'shortcut-edit-badge';
      editBadge.textContent = '✎';

      btn.appendChild(iconWrap);
      btn.appendChild(titleSpan);
      btn.appendChild(editBadge);

      btn.addEventListener('click', () => {
        triggerHaptic(18);
        playMechanicalClick('Enter');
        if (isEditingShortcuts) {
          openShortcutModal(sc);
        } else {
          openUrlInSidePane(sc.url);
        }
      });

      shortcutsListEl.appendChild(btn);
    });
  }

  function openShortcutModal(existing = null) {
    if (!shortcutModal) return;
    editingShortcutId = existing ? existing.id : null;
    shortcutModalTitle.textContent = existing ? 'Edit Glowing Shortcut' : 'Add Glowing Site Shortcut';
    scNameInput.value = existing ? existing.name : '';
    scUrlInput.value = existing ? existing.url : 'https://';
    scIconInput.value = existing ? (existing.icon || '') : '';
    scGlowSelect.value = existing ? (existing.glow || '#4deeea') : '#4deeea';
    if (deleteShortcutBtn) {
      deleteShortcutBtn.classList.toggle('hidden', !existing);
    }
    shortcutModal.classList.remove('hidden');
    scNameInput.focus();
  }

  function closeShortcutModal() {
    if (shortcutModal) shortcutModal.classList.add('hidden');
    editingShortcutId = null;
  }

  if (addShortcutBtn) {
    addShortcutBtn.addEventListener('click', () => openShortcutModal(null));
  }
  if (editShortcutsBtn) {
    editShortcutsBtn.addEventListener('click', () => {
      isEditingShortcuts = !isEditingShortcuts;
      document.body.classList.toggle('editing-shortcuts', isEditingShortcuts);
      editShortcutsBtn.classList.toggle('active', isEditingShortcuts);
      editShortcutsBtn.textContent = isEditingShortcuts ? 'Done' : 'Edit';
    });
  }
  if (closeShortcutModalBtn) {
    closeShortcutModalBtn.addEventListener('click', closeShortcutModal);
  }
  if (saveShortcutBtn) {
    saveShortcutBtn.addEventListener('click', () => {
      const name = (scNameInput.value || '').trim();
      const rawUrl = (scUrlInput.value || '').trim();
      if (!name || !rawUrl) return;
      const url = normalizeUrlInput(rawUrl);
      const icon = (scIconInput.value || '').trim();
      const glow = scGlowSelect.value || '#4deeea';

      if (editingShortcutId) {
        const idx = shortcuts.findIndex(s => s.id === editingShortcutId);
        if (idx >= 0) {
          shortcuts[idx] = { ...shortcuts[idx], name, url, icon, glow };
        }
      } else {
        shortcuts.push({
          id: 'sc_' + Date.now(),
          name,
          url,
          icon,
          glow
        });
      }
      saveShortcuts();
      renderShortcuts();
      closeShortcutModal();
    });
  }
  if (deleteShortcutBtn) {
    deleteShortcutBtn.addEventListener('click', () => {
      if (!editingShortcutId) return;
      shortcuts = shortcuts.filter(s => s.id !== editingShortcutId);
      saveShortcuts();
      renderShortcuts();
      closeShortcutModal();
    });
  }

  // =========================================================
  // INDEPENDENT SIDE LIVE WEBSITE BROWSER (Next to Keyboard)
  // =========================================================
  const webHistory = [];
  let currentWebUrl = 'https://en.m.wikipedia.org';
  let useCompatProxy = false;
  const paneSizes = ['size-medium', 'size-wide', 'size-compact'];
  let paneSizeIdx = 0;

  function normalizeUrlInput(input) {
    const trimmed = (input || '').trim();
    if (!trimmed) return 'https://en.m.wikipedia.org';
    if (/^https?:\/\//i.test(trimmed)) return trimmed;
    if (trimmed.includes('.') && !trimmed.includes(' ')) {
      return 'https://' + trimmed;
    }
    return `https://duckduckgo.com/?q=${encodeURIComponent(trimmed)}`;
  }

  function toEmbedFriendlyUrl(url) {
    try {
      const u = new URL(url);
      // Convert YouTube watch links or youtu.be links to embeddable player automatically
      if ((u.hostname.includes('youtube.com')) && u.pathname === '/watch') {
        const v = u.searchParams.get('v');
        if (v) return `https://www.youtube.com/embed/${encodeURIComponent(v)}?autoplay=1`;
      }
      if (u.hostname === 'youtu.be') {
        const v = u.pathname.replace('/', '');
        if (v) return `https://www.youtube.com/embed/${encodeURIComponent(v)}?autoplay=1`;
      }
    } catch (_) {}
    return url;
  }

  function showWebPane(show) {
    if (!webPane) return;
    webPane.classList.toggle('hidden', !show);
    if (webPaneToggleBtn) webPaneToggleBtn.classList.toggle('active', show);
  }

  function openUrlInSidePane(rawInput, pushHistory = true) {
    const targetUrl = normalizeUrlInput(rawInput);
    if (pushHistory && currentWebUrl && currentWebUrl !== targetUrl) {
      webHistory.push(currentWebUrl);
    }
    currentWebUrl = targetUrl;
    if (webUrlInput) webUrlInput.value = targetUrl;
    showWebPane(true);

    if (!webIframe) return;
    if (useCompatProxy) {
      webIframe.src = `/api/proxy?url=${encodeURIComponent(targetUrl)}`;
      if (webStatusText) webStatusText.textContent = `Compat Proxy Mode • ${targetUrl}`;
    } else {
      const embedUrl = toEmbedFriendlyUrl(targetUrl);
      webIframe.src = embedUrl;
      if (webStatusText) webStatusText.textContent = `Live Direct View • Tap 🔓 if site refuses frame`;
    }
  }

  if (webPaneToggleBtn) {
    webPaneToggleBtn.addEventListener('click', () => {
      const isHidden = webPane && webPane.classList.contains('hidden');
      if (isHidden) {
        if (webIframe && !webIframe.getAttribute('src')) {
          openUrlInSidePane(webUrlInput ? webUrlInput.value : currentWebUrl, false);
        } else {
          showWebPane(true);
        }
      } else {
        showWebPane(false);
      }
    });
  }
  if (webCloseBtn) {
    webCloseBtn.addEventListener('click', () => showWebPane(false));
  }
  if (webGoBtn && webUrlInput) {
    webGoBtn.addEventListener('click', () => openUrlInSidePane(webUrlInput.value));
    webUrlInput.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') {
        e.preventDefault();
        openUrlInSidePane(webUrlInput.value);
      }
    });
  }
  if (webBackBtn) {
    webBackBtn.addEventListener('click', () => {
      if (webHistory.length > 0) {
        const prev = webHistory.pop();
        openUrlInSidePane(prev, false);
      }
    });
  }
  if (webReloadBtn) {
    webReloadBtn.addEventListener('click', () => openUrlInSidePane(currentWebUrl, false));
  }
  if (webProxyBtn) {
    webProxyBtn.addEventListener('click', () => {
      useCompatProxy = !useCompatProxy;
      webProxyBtn.classList.toggle('active', useCompatProxy);
      openUrlInSidePane(currentWebUrl, false);
    });
  }
  if (webResizeBtn && webPane) {
    webResizeBtn.addEventListener('click', () => {
      webPane.classList.remove(...paneSizes);
      paneSizeIdx = (paneSizeIdx + 1) % paneSizes.length;
      webPane.classList.add(paneSizes[paneSizeIdx]);
    });
  }
  if (webExternalBtn) {
    webExternalBtn.addEventListener('click', () => {
      window.open(currentWebUrl, '_blank', 'noopener');
    });
  }
  if (webHostBtn) {
    webHostBtn.addEventListener('click', () => {
      sendRaw({ type: 'open_url', url: currentWebUrl });
      if (webStatusText) webStatusText.textContent = `Sent URL to Android Tablet: ${currentWebUrl}`;
    });
  }

  // =========================================================
  // LAYOUT, LIGHTING & SETTINGS CONTROLS
  // =========================================================
  const LIGHT_MODES = [
    { id: 'light-aura', label: 'Aura' },
    { id: 'light-wave', label: 'Wave' },
    { id: 'light-breathe', label: 'Pulse' },
    { id: 'light-solid', label: 'Solid' },
    { id: 'light-off', label: 'Off' }
  ];
  const RGB_THEMES = [
    'theme-rgb-cyan',
    'theme-rgb-purple',
    'theme-rgb-emerald',
    'theme-rgb-amber',
    'theme-rgb-crimson',
    'theme-rgb-ice'
  ];

  function applyVisualPrefs() {
    document.body.classList.remove(...RGB_THEMES);
    document.body.classList.add(prefs.rgbTheme || 'theme-rgb-cyan');

    document.body.classList.remove(...LIGHT_MODES.map(m => m.id));
    document.body.classList.add(prefs.lightMode || 'light-aura');

    document.documentElement.style.setProperty('--rgb-intensity', String(prefs.brightness ?? 0.9));

    const foundLight = LIGHT_MODES.find(m => m.id === prefs.lightMode);
    if (lightModeLabel && foundLight) lightModeLabel.textContent = foundLight.label;

    document.body.classList.toggle('layout-ar', prefs.layout === 'ar');
    document.body.classList.toggle('layout-en', prefs.layout !== 'ar');
    if (langLabel) langLabel.textContent = prefs.layout === 'ar' ? '🌐 عربي' : '🌐 EN';
  }

  if (lightCycleBtn) {
    lightCycleBtn.addEventListener('click', () => {
      const idx = LIGHT_MODES.findIndex(m => m.id === prefs.lightMode);
      const next = LIGHT_MODES[(idx + 1) % LIGHT_MODES.length];
      prefs.lightMode = next.id;
      applyVisualPrefs();
      const sel = document.getElementById('light-mode-select');
      if (sel) sel.value = prefs.lightMode;
      savePrefs();
      playMechanicalClick('Tab');
    });
  }

  if (langBtn) {
    langBtn.addEventListener('click', toggleKeyboardLanguage);
  }

  document.querySelectorAll('.mode-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.mode-btn').forEach(b => b.classList.remove('active'));
      btn.classList.add('active');
      const mode = btn.getAttribute('data-mode');
      document.body.classList.remove('mode-combined', 'mode-keyboard', 'mode-trackpad');
      document.body.classList.add(mode);
      prefs.mode = mode;
      savePrefs();
      triggerHaptic(15);
    });
  });

  if (fullscreenBtn) {
    fullscreenBtn.addEventListener('click', () => {
      if (!document.fullscreenElement) {
        document.documentElement.requestFullscreen().catch(() => {});
      } else {
        document.exitFullscreen().catch(() => {});
      }
    });
  }

  if (settingsBtn) {
    settingsBtn.addEventListener('click', () => settingsModal && settingsModal.classList.remove('hidden'));
  }
  if (closeSettingsBtn) {
    closeSettingsBtn.addEventListener('click', () => settingsModal && settingsModal.classList.add('hidden'));
  }
  if (saveSettingsBtn) {
    saveSettingsBtn.addEventListener('click', () => {
      savePrefs();
      if (settingsModal) settingsModal.classList.add('hidden');
    });
  }

  function bindSettingsInputs() {
    const soundToggle = document.getElementById('sound-toggle');
    if (soundToggle) {
      soundToggle.checked = prefs.sound;
      soundToggle.addEventListener('change', (e) => { prefs.sound = e.target.checked; savePrefs(); });
    }

    const soundProfileSelect = document.getElementById('sound-profile-select');
    if (soundProfileSelect) {
      soundProfileSelect.value = prefs.soundProfile;
      soundProfileSelect.addEventListener('change', (e) => {
        prefs.soundProfile = e.target.value;
        savePrefs();
        playMechanicalClick('Enter');
      });
    }

    const soundVolSlider = document.getElementById('sound-volume-slider');
    const soundVolVal = document.getElementById('sound-volume-val');
    if (soundVolSlider) {
      soundVolSlider.value = prefs.soundVolume;
      if (soundVolVal) soundVolVal.textContent = `${Math.round(prefs.soundVolume * 100)}%`;
      soundVolSlider.addEventListener('input', (e) => {
        prefs.soundVolume = parseFloat(e.target.value);
        if (soundVolVal) soundVolVal.textContent = `${Math.round(prefs.soundVolume * 100)}%`;
        savePrefs();
      });
    }

    const lightModeSelect = document.getElementById('light-mode-select');
    if (lightModeSelect) {
      lightModeSelect.value = prefs.lightMode;
      lightModeSelect.addEventListener('change', (e) => {
        prefs.lightMode = e.target.value;
        applyVisualPrefs();
        savePrefs();
      });
    }

    const rgbSelect = document.getElementById('rgb-theme-select');
    if (rgbSelect) {
      rgbSelect.value = prefs.rgbTheme;
      rgbSelect.addEventListener('change', (e) => {
        prefs.rgbTheme = e.target.value;
        applyVisualPrefs();
        savePrefs();
      });
    }

    const brightSlider = document.getElementById('brightness-slider');
    const brightVal = document.getElementById('brightness-val');
    if (brightSlider) {
      brightSlider.value = prefs.brightness;
      if (brightVal) brightVal.textContent = `${Math.round(prefs.brightness * 100)}%`;
      brightSlider.addEventListener('input', (e) => {
        prefs.brightness = parseFloat(e.target.value);
        if (brightVal) brightVal.textContent = `${Math.round(prefs.brightness * 100)}%`;
        applyVisualPrefs();
        savePrefs();
      });
    }

    const sensitivitySlider = document.getElementById('sensitivity-slider');
    const sensitivityVal = document.getElementById('sensitivity-val');
    if (sensitivitySlider) {
      sensitivitySlider.value = prefs.sensitivity;
      if (sensitivityVal) sensitivityVal.textContent = `${prefs.sensitivity.toFixed(1)}x`;
      sensitivitySlider.addEventListener('input', (e) => {
        prefs.sensitivity = parseFloat(e.target.value);
        if (sensitivityVal) sensitivityVal.textContent = `${prefs.sensitivity.toFixed(1)}x`;
        savePrefs();
      });
    }

    const accelToggle = document.getElementById('accel-toggle');
    if (accelToggle) {
      accelToggle.checked = prefs.acceleration;
      accelToggle.addEventListener('change', (e) => { prefs.acceleration = e.target.checked; savePrefs(); });
    }

    const tapClickToggle = document.getElementById('tap-click-toggle');
    if (tapClickToggle) {
      tapClickToggle.checked = prefs.tapToClick;
      tapClickToggle.addEventListener('change', (e) => { prefs.tapToClick = e.target.checked; savePrefs(); });
    }

    const hapticToggle = document.getElementById('haptic-toggle');
    if (hapticToggle) {
      hapticToggle.checked = prefs.haptic;
      hapticToggle.addEventListener('change', (e) => { prefs.haptic = e.target.checked; savePrefs(); });
    }
  }

  // Initialize
  loadSavedPrefs();
  applyVisualPrefs();
  bindSettingsInputs();
  loadShortcuts();
  renderShortcuts();
  checkHostUpdateVersion();
  connect();

})();
