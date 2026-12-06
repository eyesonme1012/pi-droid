(function () {
  if (window.__piDroidBridge) return;
  window.__piDroidBridge = true;

  var bridge = window.PiDroid;
  if (!bridge) return;

  var legacy = typeof bridge.share === "function";
  var hasBridge = legacy || typeof bridge.postMessage === "function";

  var call = function (op, payload) {
    if (legacy) {
      var token = window.__piDroidToken;
      if (!token) return;
      if (op === "share") bridge.share(token, String(payload.text));
      else if (op === "copy") bridge.copy(token, String(payload.text));
      else if (op === "saveBase64") bridge.saveBase64(token, String(payload.name), String(payload.mime || ""), String(payload.data));
      else if (op === "keepAwake") bridge.keepAwake(token, !!payload.enabled);
      else if (op === "setPageTheme") bridge.setPageTheme(token, String(payload.color || ""), !!payload.dark);
    } else if (typeof bridge.postMessage === "function") {
      bridge.postMessage(JSON.stringify(Object.assign({ op: op }, payload)));
    }
  };

  // Blob downloads are triggered from native code; keep one stable entry point.
  window.__piDroidSaveBase64 = function (name, mime, data) {
    call("saveBase64", { name: name, mime: mime, data: data });
  };

  // pi-web is a PWA; native share is the one Web API worth polyfilling.
  try {
    if (!navigator.share && hasBridge) {
      Object.defineProperty(navigator, "share", {
        configurable: true,
        value: function (data) {
          var text = "";
          if (data) text = data.text || data.title || data.url || "";
          if (text) call("share", { text: String(text) });
          return Promise.resolve();
        }
      });
    }
  } catch (e) {
    /* navigator.share is read-only on some WebView builds */
  }

  // Blob downloads cannot be handed to DownloadManager; expose a native saver
  // so links that carry a blob: URL still land in Download/PiDroid.
  try {
    if (!window.__piDroidBlobDownload) {
      window.__piDroidBlobDownload = function (url, name, mime) {
        return fetch(url)
          .then(function (r) { return r.blob(); })
          .then(function (blob) {
            return new Promise(function (resolve, reject) {
              var reader = new FileReader();
              reader.onload = function () {
                call("saveBase64", {
                  name: name || "download.bin",
                  mime: mime || blob.type || "application/octet-stream",
                  data: String(reader.result)
                });
                resolve(true);
              };
              reader.onerror = reject;
              reader.readAsDataURL(blob);
            });
          });
      };
    }
  } catch (e) {
    /* ignore */
  }

  // Keep the screen awake while an agent turn is visibly streaming.
  try {
    var last = false;
    var check = function () {
      var streaming = !!document.querySelector('[data-streaming="true"], .pi-streaming, [aria-busy="true"]');
      if (streaming !== last) {
        last = streaming;
        if (hasBridge) call("keepAwake", { enabled: streaming });
      }
    };
    var observer = new MutationObserver(check);
    observer.observe(document.documentElement, { subtree: true, attributes: true, attributeFilter: ["data-streaming", "class", "aria-busy"] });
    check();
  } catch (e) {
    /* ignore */
  }

  // Sync native status bar color with the actual pixel color at the top of
  // the page. pi-web has many themes, so hardcoding light/dark is not enough.
  var topBackgroundColor = function () {
    try {
      var el = document.elementFromPoint(Math.floor(window.innerWidth / 2), 1) || document.body;
      while (el) {
        var color = getComputedStyle(el).backgroundColor;
        if (color && color !== "transparent" && color !== "rgba(0, 0, 0, 0)") {
          var parts = color.match(/[\d.]+/g);
          if (parts && parts.length >= 3) {
            if (parts.length >= 4 && Number(parts[3]) === 0) {
              /* fully transparent, keep walking */
            } else {
              return "#" + [0, 1, 2].map(function (i) {
                var v = Math.max(0, Math.min(255, Math.round(Number(parts[i]))));
                return ("0" + v.toString(16)).slice(-2);
              }).join("");
            }
          }
        }
        el = el.parentElement;
      }
    } catch (e) {
      /* ignore */
    }
    return "";
  };

  try {
    var emitTheme = function () {
      var dark = document.documentElement.classList.contains("dark");
      var color = topBackgroundColor();
      if (hasBridge) call("setPageTheme", { color: color, dark: !!dark });
    };
    if (hasBridge) {
      var themeObserver = new MutationObserver(emitTheme);
      themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ["class", "data-theme"]
      });
      emitTheme();
    }
  } catch (e) {
    /* ignore */
  }

  // The native top bar already sits below the status bar, so pi-web must not
  // add its own safe-area padding again.
  try {
    if (!document.getElementById("pi-droid-layout")) {
      var layoutStyle = document.createElement("style");
      layoutStyle.id = "pi-droid-layout";
      layoutStyle.textContent =
        'div[style*="--top-bar-height"][style*="safe-area-inset-top"] { padding-top: 0 !important; height: var(--top-bar-height) !important; }';
      document.head.appendChild(layoutStyle);
    }
  } catch (e) {
    /* ignore */
  }

  document.documentElement.classList.add("pi-droid");
})();
