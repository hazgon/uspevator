// Platform callbacks for executing the actual HAP bytecode in Huawei's JerryScript.
var pageVM,
  now = 1800000000000,
  active = null,
  incoming = null,
  sent = [],
  mem = {},
  jobs = {},
  counter = 0;
var motor = [],
  played = [],
  bright = [],
  audio = {
    play: function () {
      played.push(this.src);
    },
    stop: function () {}
  };
var console = { info: function () {}, error: function () {}, log: function () {} };
Date.now = function () {
  return now;
};
var AceViewModel = typeof ViewModel === 'function' ? ViewModel : null;
ViewModel = function (d) {
  if (AceViewModel) pageVM = new AceViewModel(d);
  else {
    // The full behavioral fixture uses the JS heap to retain every native call and render node.
    // The separate entry and live-render tests instantiate the actual ACE Lite ViewModel.
    pageVM = {};
    for (var key in d.data) pageVM[key] = d.data[key];
    for (var method in d) if (typeof d[method] === 'function') pageVM[method] = d[method];
    pageVM.$render = d.render;
  }
  return pageVM;
};
function initStyleSheet(styles) {}
var nativeCalls = [], routes = [], denyNatives = false;
function _c(name, props, children) {
  return { name: name, props: props, children: children || [] };
}
function _i(condition, make) {
  return condition() ? make() : null;
}
function setInterval(fn) {
  active = fn;
  return 1;
}
function clearInterval() {
  active = null;
}
function setTimeout(fn, delay) {
  jobs[++counter] = { fn: fn, at: now + delay };
  return counter;
}
function clearTimeout(i) {
  delete jobs[i];
}
function advance(ms) {
  var end = now + ms,
    steps = 0;
  while (++steps < 300) {
    var earliest = null;
    for (var k in jobs)
      if (jobs[k].at <= end && (!earliest || jobs[k].at < jobs[earliest].at)) earliest = k;
    if (!earliest) break;
    now = jobs[earliest].at;
    var fn = jobs[earliest].fn;
    delete jobs[earliest];
    fn();
  }
  now = end;
  if (active) active();
}
function requireNative(name) {
  nativeCalls.push(name);
  if (denyNatives) throw new Error('module unavailable');
  if (name === 'system.router') return { replace: function (target) { routes.push(target.uri); } };
  if (name === 'system.wearengine')
    return {
      getWearEngineVersion: function (o) {
        o.complete('6.0.0.401');
      },
      setPackageName: function (o) {
        o.complete();
      },
      setFingerprint: function (o) {
        if (o.complete) o.complete();
      },
      setSignature: function (o) {
        if (o.complete) o.complete();
      },
      unsubscribeMsg: function () {
        incoming = null;
      },
      subscribeMsg: function (o) {
        incoming = o.success;
        incoming({ isRegister: true });
      },
      sendMsg: function (o) {
        sent.push(JSON.parse(o.message));
        if (o.success) o.success();
      }
    };
  if (name === 'system.storage')
    return {
      get: function (o) {
        o.success(mem[o.key] || o.default);
      },
      set: function (o) {
        mem[o.key] = o.value;
        o.success();
      }
    };
  if (name === 'system.brightness')
    return {
      setKeepScreenOn: function (o) {
        bright.push(o.keepScreenOn);
      }
    };
  if (name === 'system.vibrator')
    return {
      vibrate: function (o) {
        motor.push(o.mode);
      }
    };
  if (name === 'system.audio') return audio;
  throw new Error('unexpected platform module ' + name);
}
