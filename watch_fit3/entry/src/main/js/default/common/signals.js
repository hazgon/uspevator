// The intervals match Android SignalSchedule. The motor exposes two preset lengths on Lite.
var timeout = null,
  second = null,
  audio = null,
  motor = null;
var current = '',
  armed = false,
  warned = false,
  continuous = false,
  warningEnd = 0,
  pulseAt = 0;
var sustaining = false;
var wantedSound = false,
  wantedVib = true,
  state = null,
  anchor = 0,
  error = null;
function native(name) {
  try {
    return requireNative(name);
  } catch (e) {
    return null;
  }
}
function stopAudio() {
  if (audio) {
    try {
      audio.loop = false;
      audio.stop();
    } catch (e) {}
  }
  continuous = false;
}
function cancel() {
  if (timeout !== null) clearTimeout(timeout);
  if (second !== null) clearTimeout(second);
  timeout = second = null;
  sustaining = false;
  stopAudio();
}
function vibrate(mode) {
  if (!wantedVib) return;
  if (!motor) motor = native('system.vibrator');
  try {
    if (!motor) throw new Error();
    motor.vibrate({
      mode: mode,
      fail: function () {
        if (error) error('Вибрация недоступна');
      }
    });
  } catch (e) {
    if (error) error('Вибрация недоступна');
  }
}
function tone(file, loop) {
  if (!wantedSound || (loop && continuous)) return;
  if (!audio) audio = native('system.audio');
  try {
    if (!audio) throw new Error();
    audio.onerror = function () {
      continuous = false;
      if (error) error('Fit 3 не разрешил звук');
    };
    audio.src = 'internal://app/rawfile/' + file + '.mp3';
    audio.loop = loop;
    audio.play();
    continuous = loop;
  } catch (e) {
    if (error) error('Fit 3 не разрешил звук');
  }
}
function tick() {
  if (timeout !== null) clearTimeout(timeout);
  timeout = null;
  var now = Date.now();
  if (!state || state.phase !== 'running' || now - anchor > 16000 || (!wantedSound && !wantedVib)) {
    cancel();
    return;
  }
  var base = state.o - (now - anchor),
    safe = state.g - (now - anchor),
    delay;
  if (base > 0) {
    armed = true;
    warned = false;
    warningEnd = pulseAt = 0;
    stopAudio();
    delay = base;
  } else if (!warned && (armed || base >= -500)) {
    warned = true;
    warningEnd = now + 270;
    pulseAt = 0;
    tone('warning', false);
    vibrate('short');
    if (wantedVib)
      second = setTimeout(function () {
        second = null;
        vibrate('short');
      }, 170);
    delay = 270;
  } else if (now < warningEnd) delay = warningEnd - now;
  else if (safe <= 0) {
    if (!sustaining) {
      pulseAt = 0;
      sustaining = true;
    }
    warned = true;
    tone('continuous', true);
    if (now >= pulseAt) {
      vibrate('long');
      pulseAt = now + 1000;
    }
    delay = Math.max(1, pulseAt - now);
  } else {
    warned = true;
    if (now >= pulseAt) {
      tone('pulse', false);
      vibrate('short');
      var reserve = state.g - state.o,
        fraction = reserve > 0 ? Math.max(0, Math.min(1, safe / reserve)) : 0;
      pulseAt = now + 100 + Math.round(2900 * fraction);
    }
    delay = Math.min(safe, pulseAt - now);
  }
  timeout = setTimeout(tick, Math.max(1, Math.min(delay, 16001 - (now - anchor))));
}
export function updateSignals(snapshot, at, sound, vib, onError) {
  var key = snapshot && snapshot.k;
  if (key !== current) {
    cancel();
    current = key;
    armed = warned = false;
    warningEnd = pulseAt = 0;
  }
  if (sound !== wantedSound || vib !== wantedVib) {
    cancel();
    pulseAt = 0;
  }
  if (!snapshot || snapshot.phase !== 'running') {
    cancel();
    warningEnd = pulseAt = 0;
  }
  state = snapshot;
  anchor = at;
  wantedSound = sound;
  wantedVib = vib;
  error = onError;
  tick();
}
export function stopSignals() {
  cancel();
  state = null;
  current = '';
  armed = warned = false;
  warningEnd = pulseAt = 0;
}

export function preview(sound, vib, onError) {
  wantedSound = sound;
  wantedVib = vib;
  error = onError;
  if (second !== null) clearTimeout(second);
  tone('warning', false);
  vibrate('short');
  if (vib)
    second = setTimeout(function () {
      second = null;
      vibrate('short');
    }, 170);
}
