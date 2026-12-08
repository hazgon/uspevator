// Boot the actual entry bytecode with the OpenHarmony ViewModel, just as a new process would.
var page = pageVM,
  checks = 0;
function check(value, label) {
  if (!value) {
    print('FAIL ' + label);
    throw new Error(label);
  }
  checks++;
}
function labels(node, result) {
  if (!node) return;
  if (Array.isArray(node)) {
    for (var i = 0; i < node.length; i++) labels(node[i], result);
    return;
  }
  var attrs = node.props && node.props.attrs;
  if (attrs && attrs.value !== undefined)
    result.push(typeof attrs.value === 'function' ? attrs.value() : attrs.value);
  labels(node.children, result);
}
function visible(label) {
  var result = [];
  labels(page.$render(), result);
  return result.indexOf(label) >= 0;
}
check(
  visible('Успеватор') && visible('Настройки'),
  'screen renders before any lifecycle callbacks'
);
check(!nativeCalls.length, 'no native modules loaded during evaluation');
page.onShow();
check(
  visible('Настройки') && !nativeCalls.length,
  'native initialization waits for a visible frame'
);
page.onHide();
advance(300);
check(
  !routes.length && nativeCalls.indexOf('system.storage') < 0,
  'early exit cancels launch work'
);
denyNatives = true;
page.onShow();
advance(300);
check(visible('Настройки'), 'entry survives unavailable platform services');
page.onHide();
denyNatives = false;
page.onShow();
advance(300);
var connected = page.status.indexOf('Подключение') === 0;
check(connected ? routes[0] === 'pages/plan/plan' : !routes.length, 'route matches the edition');
check(nativeCalls.indexOf('system.wearengine') < 0, 'launcher never loads the messaging module');
page.settings();
check(visible('Звук · выкл.') && visible('Вибрация · вкл.'), 'local settings are visible');
page.test();
advance(200);
check(motor.join(',') === 'short,short' && !played.length, 'offline haptic default');
page.sound();
check(mem['fit3.alerts.v1'] === '11' && visible('Звук · вкл.'), 'sound saved on watch');
page.vibration();
page.test();
advance(200);
check(
  mem['fit3.alerts.v1'] === '10' && motor.length === 2 && played.length === 1,
  'independent channels'
);
page.lock();
check(visible('Снять блокировку') && !visible('Проверить сигнал'), 'accidental touches locked');
page.unlock();
advance(4600);
check(visible('Снять блокировку'), 'unlock request times out');
page.unlock();
page.confirm();
check(visible('Настройки') && mem['fit3.lock.v1'] === '0', 'unlock works');
page.onHide();
check(bright[bright.length - 1] === false, 'release display request on exit');
print('PASS ' + checks + ' packaged launcher checks');
