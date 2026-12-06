(function () {
  if (window.__piDroidBridge) return;
  window.__piDroidBridge = true;

  var bridge = window.PiDroid;
  if (!bridge) return;

  // pi-web is a PWA; native share is the one Web API worth polyfilling.
  try {
    if (!navigator.share && typeof bridge.share === "function") {
      Object.defineProperty(navigator, "share", {
        configurable: true,
        value: function (data) {
          var text = "";
          if (data) text = data.text || data.title || data.url || "";
          if (text) bridge.share(String(text));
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
                bridge.saveBase64(name || "download.bin", mime || blob.type || "application/octet-stream", String(reader.result));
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
        if (typeof bridge.keepAwake === "function") bridge.keepAwake(streaming);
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
      if (typeof bridge.setPageTheme === "function") bridge.setPageTheme(color, !!dark);
    };
    if (typeof bridge.setPageTheme === "function") {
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
