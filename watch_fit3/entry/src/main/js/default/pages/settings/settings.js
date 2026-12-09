import { alertsKey, lockKey, decodeAlerts, encodeAlerts, keepScreen } from '../../common/local.js';
import { preview, stopSignals } from '../../common/signals.js';

var current = null, storage = null, generation = 0, deadline = null, unlockTimer = null;
var prefs = { sound: false, vib: true }, saving = false;

function show(page, mode, hint) {
  page.editing = mode === 'edit';
  page.locked = mode === 'locked';
  page.confirming = mode === 'confirm';
  page.retry = mode === 'retry';
  page.hint = hint;
  page.backLabel = page.confirming ? 'Отмена' : 'Назад';
}
function edit(page) {
  show(page, 'edit', 'Сигналы на часах');
  page.soundText = 'Звук · ' + (prefs.sound ? 'вкл.' : 'выкл.');
  page.vibText = 'Вибрация · ' + (prefs.vib ? 'вкл.' : 'выкл.');
}
function locked(page) { show(page, 'locked', 'Касания заблокированы'); }

function cancelDeadline() {
  if (deadline !== null) clearTimeout(deadline);
  deadline = null;
}
function load(page) {
  var ticket = ++generation;
  saving = false;
  cancelDeadline();
  show(page, 'loading', 'Загрузка настроек…');
  function fail() {
    if (ticket !== generation) return;
    generation++;
    cancelDeadline();
    show(page, 'retry', 'Не удалось прочитать настройки');
  }
  function read(key, done) {
    try {
      storage.get({ key: key, default: '', fail: fail, success: function (value) {
        if (ticket === generation) done(value);
      } });
    } catch (e) { fail(); }
  }
  deadline = setTimeout(fail, 2500);
  try { storage = requireNative('system.storage'); } catch (e) { fail(); return; }
  read(lockKey, function (value) {
    if (value === '1') {
      generation++;
      cancelDeadline();
      locked(page);
      return;
    }
    read(alertsKey, function (value) {
      generation++;
      cancelDeadline();
      prefs = { sound: false, vib: true };
      decodeAlerts(value, prefs);
      edit(page);
    });
  });
}
function write(page, key, value, done) {
  if (saving) return;
  saving = true;
  page.note = 'Сохранение…';
  var ticket = ++generation;
  function finish(ok) {
    if (ticket !== generation) return;
    generation++;
    cancelDeadline();
    saving = false;
    if (ok) {
      page.note = 'Сохранено';
      done();
    } else {
      page.note = 'Не удалось подтвердить запись';
      load(page);
    }
  }
  deadline = setTimeout(function () { finish(false); }, 2500);
  try {
    storage.set({ key: key, value: value, success: function () { finish(true); },
      fail: function () { finish(false); } });
  } catch (e) { finish(false); }
}
function change(page, sound, vib) {
  if (!page.editing) return;
  write(page, alertsKey, encodeAlerts(sound, vib), function () {
    prefs.sound = sound;
    prefs.vib = vib;
    edit(page);
  });
}
function clearUnlock() {
  if (unlockTimer !== null) clearTimeout(unlockTimer);
  unlockTimer = null;
}
function hide() {
  if (!current) return;
  current = null;
  generation++;
  cancelDeadline();
  clearUnlock();
  stopSignals();
  keepScreen(false);
}

export default {
  data: {
    editing: false, locked: false, confirming: false, retry: false,
    hint: 'Загрузка настроек…', soundText: 'Звук · выкл.', vibText: 'Вибрация · вкл.',
    backLabel: 'Назад', note: ''
  },
  onShow: function () {
    if (current === this) return;
    current = this;
    this.note = '';
    keepScreen(true);
    load(this);
  },
  onHide: hide, onDestroy: hide,
  reload: function () { if (this.retry) load(this); },
  sound: function () { change(this, !prefs.sound, prefs.vib); },
  vibration: function () { change(this, prefs.sound, !prefs.vib); },
  test: function () {
    if (!this.editing) return;
    if (!prefs.vib && !prefs.sound) { this.note = 'Оба сигнала выключены'; return; }
    var page = this;
    page.note = 'Два коротких импульса';
    preview(prefs.sound, prefs.vib, function (message) {
      if (current === page) page.note = message;
    });
  },
  lock: function () {
    if (!this.editing) return;
    var page = this;
    write(page, lockKey, '1', function () { locked(page); });
  },
  unlock: function () {
    if (!this.locked) return;
    var page = this;
    page.note = '';
    show(page, 'confirm', 'Снять блокировку касаний?');
    clearUnlock();
    unlockTimer = setTimeout(function () {
      unlockTimer = null;
      if (current === page && page.confirming) locked(page);
    }, 4500);
  },
  confirm: function () {
    if (!this.confirming) return;
    clearUnlock();
    var page = this;
    write(page, lockKey, '0', function () { load(page); });
  },
  swipe: function (event) {
    if (event.direction === 'right') this.back();
  },
  back: function () {
    if (this.locked || saving) return;
    if (this.confirming) { clearUnlock(); locked(this); return; }
    try { requireNative('system.router').replace({ uri: 'pages/index/index' }); }
    catch (e) { this.note = 'Не удалось открыть главный экран'; }
  }
};
