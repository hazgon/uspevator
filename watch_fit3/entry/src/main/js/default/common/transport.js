// Adapted from Huawei Device Co., Ltd., Wear Engine Lite 5.0.2.306 (Apache-2.0).
// Only authenticated short text messages are needed by the timer. File and ping APIs are omitted.
var peer = 'ru.uspevator.app';
var fingerprint = 'F914F8E195A980FF7E97C33EE195860F7482C9F03F4BCEC81F8BA90381AC8E02';
export function openChannel(ready, receive, fail) {
  var engine = null,
    api = null,
    open = true;
  function failed() {
    if (open) fail();
  }
  function subscribe(build) {
    if (!open) return;
    try {
      api = build >= 401 ? engine : FeatureAbility;
      if (build >= 401) api.unsubscribeMsg();
      api.subscribeMsg({
        fail: failed,
        success: function (data) {
          if (!open) return;
          if (!data || data.isRegister) {
            ready();
            return;
          }
          if (!data.isFileType && typeof data.message === 'string') receive(data.message);
        }
      });
    } catch (e) {
      failed();
    }
  }
  function bind(build) {
    if (!open) return;
    if (build < 302) {
      subscribe(build);
      return;
    } // These builds read supportLists in config.json.
    var rejected = false;
    function reject() {
      rejected = true;
      failed();
    }
    function setKey() {
      if (!open || rejected) return;
      engine.setFingerprint({
        appName: peer,
        appCert: fingerprint,
        fail: reject,
        complete: function () {
          if (!rejected) subscribe(build);
        }
      });
    }
    if (build >= 303) engine.setPackageName({ appName: peer, fail: reject, complete: setKey });
    else setKey();
  }
  return {
    start: function () {
      try {
        engine = requireNative('system.wearengine');
        engine.getWearEngineVersion({
          sdkVersion: '3',
          complete: function (v) {
            try {
              var parts = String(v || '').split('.');
              bind(Number(parts[parts.length - 1]) || 0);
            } catch (e) {
              failed();
            }
          },
          fail: failed
        });
      } catch (e) {
        failed();
      }
    },
    send: function (message, onFail) {
      if (!api || !open) {
        onFail();
        return;
      }
      try {
        api.sendMsg({
          deviceId: 'remote',
          bundleName: peer,
          abilityName: '',
          message: message,
          success: function () {},
          fail: onFail
        });
      } catch (e) {
        onFail();
      }
    },
    close: function () {
      open = false;
      try {
        if (api) api.unsubscribeMsg();
      } catch (e) {}
      api = null;
    }
  };
}
