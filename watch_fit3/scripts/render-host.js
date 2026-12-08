// Native UI components consume attributes and keep native handles. Keep only labels in this heap-limited render test.
var OriginalVM = ViewModel,
  pg,
  labels = [],
  jobs = [],
  time = 1800000000000,
  rx,
  output,
  frame;
ViewModel = function (data) {
  pg = new OriginalVM(data);
  return pg;
};
Date.now = function () {
  return time;
};
function initStyleSheet() {}
function _c(n, p, c) {
  var v = p && p.attrs && p.attrs.value;
  if (v) {
    labels.push(typeof v === 'function' ? v() : v);
  }
  return 1;
}
function _i(check, build) {
  return check() ? build() : 0;
}
function setTimeout(fn) {
  jobs.push(fn);
  return jobs.length;
}
function clearTimeout() {}
function setInterval(fn) {
  frame = fn;
  return 1;
}
function clearInterval() {}
function requireNative(n) {
  if (n === 'system.storage')
    return {
      get: function (o) {
        o.success('');
      },
      set: function (o) {
        o.success();
      }
    };
  if (n === 'system.brightness') return { setKeepScreenOn: function () {} };
  if (n === 'system.wearengine')
    return {
      getWearEngineVersion: function (o) {
        o.complete('6.0.0.401');
      },
      setPackageName: function (o) {
        o.complete();
      },
      setFingerprint: function (o) {
        o.complete();
      },
      unsubscribeMsg: function () {},
      subscribeMsg: function (o) {
        rx = o.success;
        rx({ isRegister: true });
      },
      sendMsg: function (o) {
        output = JSON.parse(o.message);
      }
    };
  return {};
}
