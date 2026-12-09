import { decodeAlerts, encodeAlerts, alertsKey, lockKey, keepScreen } from '../../common/local.js';
import { openChannel } from '../../common/transport.js';
import { updateSignals, stopSignals, preview } from '../../common/signals.js';

var p,
  client,
  snap = null,
  at = 0,
  seq = -1,
  sid = '',
  pending = '',
  sentAt = 0,
  lastGet = 0,
  timer = null,
  registered = false,
  visible = false;
var locked = false,
  unlockUntil = 0,
  prefs = { sound: false, vib: true },
  store = null,
  storageReady = false,
  reading = false,
  serial = 0;
var writes = {},
  writing = false,
  savingPrefs = false,
  pendingRead = false,
  lastSecond = -1,
  enrol = 0,
  lastAttempt = 0;
var idCounter = 0, pendingStart = null;
function id() {
  return Date.now().toString(36) + '-' + (++idCounter).toString(36) + '-' + Math.floor(Math.random() * 2147483647).toString(36);
}
function pad(n) {
  return n < 10 ? '0' + n : String(n);
}
function clock(ms) {
  var t = Math.floor(Math.abs(ms) / 1000);
  return (
    (ms <= -1000 ? '−' : '') +
    (t >= 3600 ? Math.floor(t / 3600) + ':' : '') +
    pad(Math.floor(t / 60) % 60) +
    ':' +
    pad(t % 60)
  );
}
function wall(n) {
  if (n < 0) return '—';
  var d = new Date(n);
  return pad(d.getHours()) + ':' + pad(d.getMinutes());
}
function notice(text) {
  p.note = text;
}
function awake(on) {
  keepScreen(on, function () { if (on) notice('Экран · системный тайм-аут'); });
}
function read(key, cb) {
  try {
    store.get({
      key: key,
      default: '',
      success: function (v) {
        cb(typeof v === 'string' ? v : '');
      },
      fail: function () {
        cb('');
      }
    });
  } catch (e) {
    cb('');
  }
}
function flush() {
  if (writing || !store) return;
  var keys = Object.keys(writes);
  if (!keys.length) return;
  var k = keys[0],
    entry = writes[k];
  delete writes[k];
  writing = true;
  function end(ok) {
    writing = false;
    if (entry.done) entry.done(ok);
    flush();
  }
  try {
    store.set({
      key: k,
      value: entry.val,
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
function save(k, v, done) {
  if (!store) {
    if (done) done(false);
    return;
  }
  writes[k] = { val: v, done: done };
  flush();
}
function load() {
  if (storageReady || reading) return;
  reading = true;
  try {
    store = requireNative('system.storage');
  } catch (e) {
    store = null;
  }
  var stamp = serial;
  read(alertsKey, function (v) {
    if (stamp === serial) decodeAlerts(v, prefs);
    read(lockKey, function (v) {
      if (stamp === serial) locked = v === '1';
      read('fit3.cmd.v1', function (v) {
        if (v.length > 0 && v.length <= 48 && !pending) pending = v;
        reading = false;
        storageReady = true;
        paint();
        if (visible && registered) get();
      });
    });
  });
}
function tx(body) {
  if (!visible || !client) return;
  body.v = 1;
  body.session = sid;
  client.send(JSON.stringify(body), function () {
    if (visible) notice('Нет ответа телефона');
  });
}
function get() {
  lastGet = Date.now();
  tx({ type: 'get', id: pending });
}
function connect() {
  lastAttempt = Date.now();
  try {
    if (client) client.close();
    var generation = ++enrol;
    client = openChannel(
      function () {
        if (generation === enrol && visible) {
          registered = true;
          get();
        }
      },
      function (raw) {
        if (visible && generation === enrol) accept(raw);
      },
      function () {
        if (generation === enrol) {
          registered = false;
          notice('Ожидание телефона');
        }
      }
    );
    client.start();
  } catch (e) {
    registered = false;
    notice('Wear Engine недоступен');
  }
}
function accept(raw) {
  var v;
  try {
    v = JSON.parse(raw);
  } catch (e) {
    return;
  }
  if (!v || typeof v !== 'object') return;
  if (v.type === 'pair' && v.v === 1 && v.session === sid &&
      typeof v.challenge === 'string' && v.challenge.length === 32) {
    for (var c = 0; c < 32; c++) {
      if ('0123456789abcdef'.indexOf(v.challenge.charAt(c)) < 0) return;
    }
    tx({ type: 'pairAck', challenge: v.challenge });
    return;
  }
  if (
    v.v !== 1 ||
    v.session !== sid ||
    typeof v.n !== 'number' ||
    v.n <= seq ||
    typeof v.rev !== 'number' ||
    ['idle', 'running', 'paused', 'done'].indexOf(v.phase) < 0 ||
    typeof v.token !== 'string'
  )
    return;
  var first = snap === null;
  seq = v.n;
  snap = v;
  at = Date.now();
  if (pending && v.ack === pending) {
    if (v.result !== 'unknown' || Date.now() - sentAt >= 7000) {
      var labels = {
        ok: 'Принято телефоном',
        phone: 'Продолжите на телефоне',
        stale: 'План изменён на телефоне',
        expired: 'Время отмены истекло',
        busy: 'Подождите и повторите',
        unknown: 'Проверьте план и нажмите ещё раз',
        unavailable: 'Команда недоступна'
      };
      pending = '';
      save('fit3.cmd.v1', '');
      notice(labels[v.result] || 'Ошибка на телефоне');
    }
  } else if (first) notice('Связь установлена');
  signals();
  paint();
}
function linked() {
  return snap && at > 0 && Date.now() - at <= 16000;
}
function signals() {
  if (visible && linked() && storageReady) updateSignals(snap, at, prefs.sound, prefs.vib, notice);
  else stopSignals();
}
function setPrefs() {
  serial++;
  var bits = encodeAlerts(prefs.sound, prefs.vib);
  savingPrefs = true;
  save(alertsKey, bits, function (ok) {
    savingPrefs = false;
    notice(ok ? 'Настройки сохранены' : 'Ошибка сохранения');
  });
  signals();
  paint();
}
function command(action) {
  if (!visible || !linked() || pending || pendingRead || !storageReady || locked || p.settings)
    return;
  var expected = snap,
    session = sid,
    request = id();
  pendingRead = true;
  // Persist the operation ID before sending a non-idempotent button event.
  save('fit3.cmd.v1', request, function (ok) {
    pendingRead = false;
    if (!ok) {
      notice('Ошибка записи команды');
      return;
    }
    pending = request;
    sentAt = Date.now();
    if (!visible || locked || !linked() || session !== sid || expected.rev !== snap.rev) {
      if (visible) get();
      return;
    }
    notice('Ждём ответ');
    tx({ type: 'cmd', id: request, action: action, rev: expected.rev, token: expected.token });
    paint();
  });
}
function paint() {
  if (!p) return;
  var s = snap,
    live = linked(),
    active = s && (s.phase === 'running' || s.phase === 'paused');
  var delta = live ? Math.max(0, Date.now() - at) : 0;
  var elapsed = s && s.phase === 'running' ? delta : 0;
  p.locked = locked;
  p.confirm = locked && Date.now() < unlockUntil;
  p.normal = !p.settings && !locked;
  p.can = !!live && !pending && !pendingRead && storageReady && p.normal;
  p.soundText = 'Звук · ' + (prefs.sound ? 'вкл.' : 'выкл.');
  p.vibText = 'Вибрация · ' + (prefs.vib ? 'вкл.' : 'выкл.');
  p.settingsLabel = prefs.sound ? 'Звук вкл.' : 'Звук выкл.';
  p.status = live ? (pending ? 'Ждём ответ' : 'На связи') : 'Нет связи';
  p.active = !!active;
  p.ready = !!(s && s.phase === 'idle' && s.has);
  p.empty = !!(s && s.phase === 'idle' && !s.has);
  p.done = !!(s && s.phase === 'done');
  p.title = !s
    ? 'Ожидание телефона'
    : active
      ? s.title
      : p.done
        ? 'План завершён'
        : p.ready
          ? 'Готово к старту'
          : 'Пока нет задач';
  p.context = !s ? 'Успеватор' : active ? 'Дело ' + (s.i + 1) + ' из ' + s.total : 'План дня';
  p.base = active ? clock(s.o - elapsed) : '';
  p.safe = active ? clock(s.g - elapsed) : '';
  var exhausted = active && s.g - elapsed <= 0;
  p.exhausted = !!exhausted;
  p.finishText = !s
    ? ''
    : p.done
      ? 'Финиш ' + wall(s.end)
      : active
        ? exhausted
          ? 'Уточнить остаток'
          : 'Прогноз ' + wall(s.forecast + (s.phase === 'paused' ? delta : 0))
        : p.ready
          ? 'Первое · ' + s.next
          : '';
  p.promised = s && s.has ? 'Обещано ' + wall(s.promise) : '';
  p.risk = s
    ? {
        neutral: 'Без запаса',
        green: 'В норме',
        yellow: 'Внимание',
        red: 'Под угрозой',
        over: 'Исчерпан'
      }[s.risk] || ''
    : '';
  p.bufferWidth = s ? Math.round(Math.max(0, Math.min(100, s.pos)) * 3) : 0;
  p.skip = !!(active && s.total - s.i > 1);
  p.pauseLabel = s && s.phase === 'paused' ? 'Продолжить' : 'Пауза';
  p.undo = !!(s && live && s.undo > delta);
  p.unlockBottom = p.confirm ? 'Отмена' : 'Снять блокировку';
}
function tick() {
  if (!visible) return;
  var now = Date.now();
  if (
    (!registered && now - lastAttempt >= 8000) ||
    (registered && !linked() && now - lastAttempt >= 20000)
  )
    connect();
  if (registered && now - lastGet >= 5000) get();
  if (snap && at > 0 && !linked()) {
    at = 0;
    stopSignals();
  }
  if (lastSecond !== Math.floor(now / 1000)) {
    lastSecond = Math.floor(now / 1000);
    paint();
  }
}
function show(page) {
  p = page;
  if (visible) return;
  visible = true;
  sid = id();
  seq = -1;
  at = 0;
  registered = false;
  page.settings = false;
  unlockUntil = 0;
  awake(true);
  load();
  connect();
  paint();
  timer = setInterval(tick, 400);
}
function hide() {
  if (pendingStart !== null) clearTimeout(pendingStart);
  pendingStart = null;
  if (!visible) return;
  visible = false;
  enrol++;
  if (timer !== null) clearInterval(timer);
  timer = null;
  stopSignals();
  awake(false);
  if (client) client.close();
  client = null;
  registered = false;
  at = 0;
}
export default {
  data: {
    settings: false,
    locked: false,
    confirm: false,
    normal: true,
    can: false,
    active: false,
    ready: false,
    empty: false,
    done: false,
    skip: false,
    undo: false,
    exhausted: false,
    status: 'Подключение',
    context: 'Успеватор',
    title: 'Ожидание телефона',
    base: '',
    safe: '',
    finishText: '',
    promised: '',
    risk: '',
    bufferWidth: 0,
    pauseLabel: 'Пауза',
    settingsLabel: 'Звук выкл.',
    soundText: 'Звук · выкл.',
    vibText: 'Вибрация · вкл.',
    unlockBottom: 'Снять блокировку',
    note: ''
  },
  onInit: function () { p = this; },
  onShow: function () {
    if (pendingStart !== null || visible) return;
    var page = this;
    pendingStart = setTimeout(function () {
      pendingStart = null;
      show(page);
    }, 100);
  },
  onHide: function () {
    hide();
  },
  onDestroy: function () {
    hide();
  },
  openSettings: function () {
    if (!locked) {
      this.settings = true;
      paint();
    }
  },
  back: function () {
    this.settings = false;
    paint();
  },
  sound: function () {
    if (!storageReady || locked || savingPrefs) return;
    prefs.sound = !prefs.sound;
    setPrefs();
  },
  vibration: function () {
    if (!storageReady || locked || savingPrefs) return;
    prefs.vib = !prefs.vib;
    setPrefs();
  },
  test: function () {
    if (!storageReady || locked) return;
    if (!prefs.sound && !prefs.vib) {
      notice('Оба сигнала выключены');
      return;
    }
    if (linked() && snap.phase === 'running' && snap.o - (Date.now() - at) <= 0) {
      notice('Идёт сигнал задачи');
      return;
    }
    notice('Проба · два импульса');
    preview(prefs.sound, prefs.vib, notice);
  },
  lock: function () {
    if (!storageReady) return;
    serial++;
    locked = true;
    this.settings = false;
    save(lockKey, '1');
    paint();
  },
  unlock: function () {
    if (!locked) return;
    unlockUntil = Date.now() < unlockUntil ? 0 : Date.now() + 4500;
    paint();
  },
  confirmUnlock: function () {
    if (locked && Date.now() < unlockUntil) {
      serial++;
      locked = false;
      unlockUntil = 0;
      save(lockKey, '0');
      paint();
    }
  },
  finish: function () {
    command('finish');
  },
  skipTask: function () {
    command('skip');
  },
  pause: function () {
    command(snap && snap.phase === 'paused' ? 'resume' : 'pause');
  },
  start: function () {
    command('start');
  },
  repeat: function () {
    command('repeat');
  },
  newList: function () {
    command('new-plan');
  },
  add: function () {
    command('add');
  },
  template: function () {
    command('choose-template');
  },
  undoTask: function () {
    command('undo');
  },
  estimate: function () {
    if (this.exhausted) command('remaining');
  }
};
