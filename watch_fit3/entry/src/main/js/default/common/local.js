// Lite modules are optional and are only opened after the initial screen has rendered.
export var alertsKey = 'fit3.alerts.v1';
export var lockKey = 'fit3.lock.v1';

export function decodeAlerts(value, prefs) {
  if (value === '00' || value === '01' || value === '10' || value === '11') {
    prefs.sound = value.charAt(0) === '1';
    prefs.vib = value.charAt(1) === '1';
  }
}

export function encodeAlerts(sound, vib) {
  return (sound ? '1' : '0') + (vib ? '1' : '0');
}

export function keepScreen(on, fail) {
  try {
    var options = { keepScreenOn: on };
    if (fail) options.fail = fail;
    requireNative('system.brightness').setKeepScreenOn(options);
  } catch (e) {
    if (on && fail) fail();
  }
}
