import { phoneLink } from '../../common/distribution.js';
import { alertsKey, lockKey, decodeAlerts, encodeAlerts, keepScreen } from '../../common/local.js';
import { preview, stopSignals } from '../../common/signals.js';

var start = null,
  unlockTimer = null,
  current = null,
  generation = 0;
var prefs = { sound: false, vib: true },
  storage = null,
  busy = false,
  loaded = false;
function notify(msg) {
  if (current) current.note = msg;
}
function face(page, which) {
  page.home = which === 'home';
  page.editing = which === 'settings';
  page.locked = which === 'locked';
  page.confirming = which === 'confirm';
}
function labels(page) {
  page.soundText = 'Звук · ' + (prefs.sound ? 'вкл.' : 'выкл.');
  page.vibText = 'Вибрация · ' + (prefs.vib ? 'вкл.' : 'выкл.');
}
function read(key, done) {
  try {
    storage.get({
      key: key,
      default: '',
      success: function (v) {
        done(v);
      },
      fail: function () {
        done('');
      }
    });
  } catch (e) {
    done('');
  }
}
function write(key, val, done) {
  if (busy) return;
  busy = true;
  function end(ok) {
    busy = false;
    if (!current) return;
    if (ok) {
      done();
      notify('Сохранено');
    } else notify('Часы не смогли сохранить настройку');
  }
  try {
    storage.set({
      key: key,
      value: val,
      success: function () {
        end(true);
      },
      fail: function () {
        end(false);
      }
    });
  } catch (e) {
    end(false);
  }
}
function begin(page, ticket) {
  if (current !== page || generation !== ticket) return;
  keepScreen(true, function () {
    notify('Удержание экрана недоступно');
  });
  try {
    storage = requireNative('system.storage');
  } catch (e) {
    storage = null;
  }
  read(alertsKey, function (value) {
    if (current !== page || generation !== ticket) return;
    decodeAlerts(value, prefs);
    labels(page);
    read(lockKey, function (value) {
      if (current !== page || generation !== ticket) return;
      loaded = true;
      if (value === '1') face(page, 'locked');
      if (phoneLink && !page.editing) {
        try {
          var router = requireNative('system.router');
          router.replace({ uri: 'pages/plan/plan' });
        } catch (e) {
          notify('Не удалось открыть план');
        }
      }
    });
  });
}
function change(page, sound, vib) {
  if (!page.editing || !loaded) return;
  write(alertsKey, encodeAlerts(sound, vib), function () {
    prefs.sound = sound;
    prefs.vib = vib;
    labels(page);
  });
}
function hide() {
  if (!current) return;
  current = null;
  generation++;
  if (start !== null) clearTimeout(start);
  if (unlockTimer !== null) clearTimeout(unlockTimer);
  start = unlockTimer = null;
  stopSignals();
  keepScreen(false, function () {});
}
export default {
  data: {
    home: true,
    editing: false,
    locked: false,
    confirming: false,
    status: phoneLink ? 'Подключение к телефону…' : 'Связь с планом в этой версии недоступна',
    soundText: 'Звук · выкл.',
    vibText: 'Вибрация · вкл.',
    note: ''
  },
  onShow: function () {
    if (current === this) return;
    var page = this,
      ticket = ++generation;
    current = page;
    loaded = false;
    start = setTimeout(function () {
      start = null;
      begin(page, ticket);
    }, 160);
  },
  onHide: hide,
  onDestroy: hide,
  settings: function () {
    if (this.home) {
      this.note = '';
      face(this, 'settings');
    }
  },
  back: function () {
    if (this.editing) {
      this.note = '';
      face(this, 'home');
    }
  },
  sound: function () {
    change(this, !prefs.sound, prefs.vib);
  },
  vibration: function () {
    change(this, prefs.sound, !prefs.vib);
  },
  test: function () {
    if (!this.editing || !loaded) return;
    if (!prefs.vib && !prefs.sound) {
      notify('Оба сигнала выключены');
      return;
    }
    notify('Два коротких импульса');
    preview(prefs.sound, prefs.vib, notify);
  },
  lock: function () {
    if (!this.editing || !loaded) return;
    var page = this;
    write(lockKey, '1', function () {
      face(page, 'locked');
    });
  },
  unlock: function () {
    if (!this.locked) return;
    var page = this;
    page.note = '';
    face(page, 'confirm');
    if (unlockTimer !== null) clearTimeout(unlockTimer);
    unlockTimer = setTimeout(function () {
      unlockTimer = null;
      if (current === page && page.confirming) face(page, 'locked');
    }, 4500);
  },
  confirm: function () {
    if (!this.confirming || !loaded) return;
    var page = this;
    write(lockKey, '0', function () {
      face(page, 'home');
    });
  },
  cancel: function () {
    if (this.confirming) face(this, 'locked');
  }
};
