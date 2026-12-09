import { phoneLink } from '../../common/distribution.js';
import { keepScreen } from '../../common/local.js';

var visible = null, afterPaint = null, openingSettings = false;
var homeStatus = phoneLink ? 'Подключение к телефону…' : 'Связь с планом в этой версии недоступна';

function navigate(page, path) {
  try {
    requireNative('system.router').replace({ uri: path });
  } catch (e) {
    openingSettings = false;
    page.status = 'Не удалось открыть экран. Попробуйте ещё раз.';
  }
}
function hide() {
  openingSettings = false;
  if (!visible) return;
  visible = null;
  if (afterPaint !== null) clearTimeout(afterPaint);
  afterPaint = null;
  keepScreen(false);
}

export default {
  data: { status: homeStatus },
  onShow: function () {
    if (visible === this) return;
    visible = this;
    if (!openingSettings) this.status = homeStatus;
    var page = this;
    afterPaint = setTimeout(function () {
      afterPaint = null;
      if (visible !== page || openingSettings) return;
      keepScreen(true);
      if (phoneLink) navigate(page, 'pages/plan/plan');
    }, 16);
  },
  onHide: hide,
  onDestroy: hide,
  settings: function () {
    openingSettings = true;
    this.status = 'Открываю настройки…';
    navigate(this, 'pages/settings/settings');
  }
};
