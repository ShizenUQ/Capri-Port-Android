/* Capri on this phone only. The PC pairing screens are the PC's: here the first screen is her brain, and the
   menu has no PC rows. It only changes words and hides PC parts of the page that is already here. */
(() => {
  'use strict';
  document.documentElement.dataset.phone = '1';
  const $ = selector => document.querySelector(selector);
  const set = (node, text) => { if (node && node.textContent !== text) node.textContent = text; };

  const wording = () => {
    set($('#pair-title'), 'Wake up Capri');
    set($('#pair .card-lead'), 'Give her a brain and she lives on this phone');
    const start = $('#native-start');
    if (start) {
      set(start, 'Choose her brain');
      if (!start.classList.contains('cyan')) start.classList.add('cyan');
    }
    set($('.drawer-name'), 'Capri');
    set($('.drawer-foot'), 'Capri on your phone');
  };

  // The PC's tabs in SETTINGS > Her brain are not offered here.
  const hidePc = () => {
    for (const node of document.querySelectorAll('button')) {
      if (/^(your pc|use pc|capri on my pc)$/i.test(node.textContent.trim()) && !node.hidden) node.hidden = true;
    }
  };

  // ---------- SETTINGS > Voice: her real voice on Fish Audio (the app plays it, so it works in other apps too) ----------
  const bridge = window.CapriAndroid;
  const make = (tag, className, text) => {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text != null) node.textContent = text;
    return node;
  };
  const read = () => { try { return JSON.parse(bridge.voiceInfo()) || {}; } catch (error) { return {}; } };
  const mountVoice = () => {
    if (!bridge || !bridge.voiceInfo || $('#phone-voice')) return;
    const calls = [...document.querySelectorAll('.nhead')].find(node => node.textContent.trim() === 'Calls');
    if (!calls) return;
    const info = read();
    const part = make('div', 'phone-voice');
    part.id = 'phone-voice';
    const head = make('h3', 'nhead', 'Voice');
    const toggle = make('button', 'nbtn wide');
    toggle.type = 'button';
    const keyField = make('span', 'field');
    const key = make('input', 'native-key');
    key.type = 'password';
    key.autocomplete = 'off';
    key.spellcheck = false;
    key.setAttribute('autocapitalize', 'none');
    key.placeholder = info.hasKey ? 'Fish Audio key saved. Paste to replace' : 'Fish Audio key';
    keyField.append(key);
    const voiceField = make('span', 'field');
    const voice = make('input', 'native-key');
    voice.type = 'text';
    voice.spellcheck = false;
    voice.setAttribute('autocapitalize', 'none');
    voice.placeholder = "Voice ID (empty is Capri's voice)";
    voice.value = info.voice || '';
    voiceField.append(voice);
    const row = make('div', 'phone-voice-row');
    const save = make('button', 'nbtn cyan', 'Save');
    const test = make('button', 'nbtn', 'Test');
    const forget = make('button', 'nbtn hot', 'Forget key');
    for (const button of [save, test, forget]) button.type = 'button';
    row.append(save, test, forget);
    const note = make('p', 'hint');
    note.setAttribute('role', 'status');
    part.append(head, toggle, keyField, voiceField, row, note);
    calls.parentNode.insertBefore(part, calls);

    let on = info.on !== false;
    const paint = () => {
      toggle.setAttribute('aria-pressed', String(on));
      toggle.textContent = on ? 'Her voice: on' : 'Her voice: off';
      forget.hidden = !read().hasKey;
    };
    const say = words => { note.textContent = words; };
    const persist = () => {
      bridge.voiceSet(JSON.stringify({ on, key: key.value.trim(), voice: voice.value.trim() }));
      if (key.value.trim()) { key.value = ''; key.placeholder = 'Fish Audio key saved. Paste to replace'; }
    };
    toggle.addEventListener('click', () => { on = !on; persist(); if (!on) bridge.voiceStop(); paint(); say(on ? '' : 'She will only type.'); });
    save.addEventListener('click', () => { persist(); paint(); say('Saved.'); });
    forget.addEventListener('click', () => { bridge.voiceSet(JSON.stringify({ key: '-' })); key.placeholder = 'Fish Audio key'; paint(); say('Key forgotten.'); });
    test.addEventListener('click', () => {
      persist();
      if (!read().hasKey) { say('Paste your Fish Audio key first.'); return; }
      say('Asking Fish Audio...');
      bridge.voiceTest("Hey choom. It's me, Capri. Can you hear me?");
    });
    window.addEventListener('capri-voice', event => {
      const result = event.detail || {};
      say(result.ok ? 'Playing. That is her voice.' : result.error || 'That did not work.');
    });
    paint();
  };

  // What the ears took down after her name (the app calls this): typed in and sent as if you had
  window.CapriHeard = text => {
    const field = $('#msg');
    const form = $('#bar');
    const send = $('#send');
    if (!field || !form || !send || typeof text !== 'string' || !text.trim()) return false;
    field.value = text.trim();
    field.dispatchEvent(new Event('input', { bubbles: true }));
    // Not connected to a brain yet (no key): the send button stays off, so nothing is sent
    if (send.disabled) { field.value = ''; field.dispatchEvent(new Event('input', { bubbles: true })); return false; }
    if (form.requestSubmit) form.requestSubmit();
    else form.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
    return true;
  };

  // SETTINGS > Voice > Say "Capri": the name wakes her while she floats over other apps
  const mountWake = () => {
    if (!bridge || !bridge.wakeInfo || $('#phone-wake')) return;
    const part = $('#phone-voice');
    if (!part) return;
    const wake = make('button', 'nbtn wide');
    wake.id = 'phone-wake';
    wake.type = 'button';
    const note = make('p', 'hint');
    const paint = () => {
      let info = {};
      try { info = JSON.parse(bridge.wakeInfo()) || {}; } catch (error) {}
      wake.setAttribute('aria-pressed', String(!!info.on));
      wake.textContent = info.on ? 'Say "Capri" to wake her: on' : 'Say "Capri" to wake her: off';
      note.textContent = info.on && !info.allowed ? 'Allow the microphone, then come back.' : 'Works while she floats over your other apps. Android shows its microphone dot.';
    };
    wake.addEventListener('click', () => {
      let info = {};
      try { info = JSON.parse(bridge.wakeInfo()) || {}; } catch (error) {}
      try { bridge.wakeSet(!info.on); } catch (error) {}
      paint();
    });
    window.addEventListener('capri-android', paint);
    part.insertBefore(wake, part.querySelector('.phone-voice-row'));
    part.insertBefore(note, part.querySelector('.phone-voice-row'));
    paint();
  };

  let queued = false;
  const tidy = () => {
    if (queued) return;
    queued = true;
    requestAnimationFrame(() => { queued = false; wording(); hidePc(); mountVoice(); mountWake(); });
  };
  new MutationObserver(tidy).observe(document.body, { childList: true, subtree: true });
  tidy();
})();
