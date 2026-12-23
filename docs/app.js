(() => {
  const REPO = "Mokidor/AtelierP";
  const RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;
  const RELEASES_PAGE = `https://github.com/${REPO}/releases`;

  // Theme management
  const root = document.documentElement;
  const themeBtn = document.getElementById("theme-toggle");
  const themeLabel = document.getElementById("theme-toggle-label");

  function currentTheme() {
    return root.getAttribute("data-theme") === "dark" ? "dark" : "light";
  }

  function applyTheme(theme, persist) {
    root.setAttribute("data-theme", theme);
    if (themeLabel) {
      themeLabel.textContent = theme === "dark" ? "浅色" : "深色";
    }
    if (themeBtn) {
      themeBtn.setAttribute(
        "aria-label",
        theme === "dark" ? "切换到浅色主题" : "切换到深色主题"
      );
    }
    if (persist) {
      try {
        localStorage.setItem("atelierp-theme", theme);
      } catch (_) {
        // Ignore storage errors in restricted contexts
      }
    }
  }

  applyTheme(currentTheme(), false);

  if (themeBtn) {
    themeBtn.addEventListener("click", () => {
      const next = currentTheme() === "dark" ? "light" : "dark";
      applyTheme(next, true);
    });
  }

  // Interactive phone preview tabs
  const phoneTabs = document.querySelectorAll(".phone-tab");
  const previewPanels = document.querySelectorAll(".preview-panel");
  const phoneTitle = document.getElementById("phone-screen-title");

  phoneTabs.forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("data-preview");
      const title = btn.getAttribute("data-title");
      phoneTabs.forEach((b) => {
        b.classList.toggle("active", b === btn);
        b.setAttribute("aria-selected", b === btn ? "true" : "false");
      });
      previewPanels.forEach((panel) => {
        panel.classList.toggle(
          "active",
          panel.getAttribute("data-preview-panel") === target
        );
      });
      if (phoneTitle && title) {
        phoneTitle.textContent = title;
      }
    });
  });

  // Quick-start guide tabs
  const guideTabs = document.querySelectorAll(".tab-btn");
  const guidePanels = document.querySelectorAll(".tab-panel");

  guideTabs.forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("data-tab");
      guideTabs.forEach((b) => {
        b.classList.toggle("active", b === btn);
        b.setAttribute("aria-selected", b === btn ? "true" : "false");
      });
      guidePanels.forEach((panel) => {
        panel.classList.toggle(
          "active",
          panel.getAttribute("data-tab-panel") === target
        );
      });
    });
  });

  // Copy code buttons
  document.querySelectorAll(".copy-btn").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const code = btn.parentElement?.querySelector("code")?.textContent || "";
      try {
        await navigator.clipboard.writeText(code.trim());
        const prev = btn.textContent;
        btn.textContent = "已复制";
        setTimeout(() => {
          btn.textContent = prev;
        }, 1600);
      } catch (_) {
        btn.textContent = "复制失败";
        setTimeout(() => {
          btn.textContent = "复制";
        }, 1600);
      }
    });
  });

  // Fetch latest GitHub Release APKs dynamically
  function formatBytes(bytes) {
    if (!Number.isFinite(bytes) || bytes <= 0) return "";
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(1)} MB`;
  }

  function formatDate(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return "";
    return d.toISOString().slice(0, 10);
  }

  function bindApkCard(key, asset, fallbackUrl) {
    const link = document.getElementById(`apk-link-${key}`);
    const info = document.getElementById(`apk-info-${key}`);
    if (!link || !info) return;

    if (asset && asset.browser_download_url) {
      link.href = asset.browser_download_url;
      link.textContent = `直接下载 (${formatBytes(asset.size) || "APK"})`;
      info.textContent = `${asset.name}`;
    } else {
      link.href = fallbackUrl;
      link.textContent = "前往 Releases 下载";
      info.textContent = "发布后将自动解析直链";
    }
  }

  async function loadLatestRelease() {
    const badgeEl = document.getElementById("release-version-badge");
    const dateEl = document.getElementById("release-date-text");
    const manifestLink = document.getElementById("release-manifest-link");
    const checksumLink = document.getElementById("release-checksum-link");
    const heroPrimaryBtn = document.getElementById("hero-primary-download");

    try {
      const resp = await fetch(RELEASE_API, {
        headers: { Accept: "application/vnd.github+json" },
      });
      if (!resp.ok) {
        throw new Error(`HTTP ${resp.status}`);
      }
      const release = await resp.json();
      const assets = Array.isArray(release.assets) ? release.assets : [];
      const releasePageUrl = release.html_url || RELEASES_PAGE;

      const arm64 = assets.find((a) => /arm64-v8a.*\.apk$/i.test(a.name));
      const armv7 = assets.find((a) => /armeabi-v7a.*\.apk$/i.test(a.name));
      const universal = assets.find((a) => /universal.*\.apk$/i.test(a.name));
      const manifestAsset = assets.find((a) => /^release-manifest\.json$/i.test(a.name));
      const checksums = assets.find((a) => /^SHA256SUMS\.txt$/i.test(a.name));

      if (badgeEl) {
        badgeEl.textContent = release.tag_name || "Latest";
      }
      if (dateEl) {
        const pub = formatDate(release.published_at);
        dateEl.textContent = pub
          ? `发布于 ${pub} · 已通过签名与 ARM ABI 校验`
          : "已发布最新签名构建";
      }
      if (manifestLink && manifestAsset && manifestAsset.browser_download_url) {
        manifestLink.href = manifestAsset.browser_download_url;
        manifestLink.hidden = false;
      }
      if (checksumLink && checksums && checksums.browser_download_url) {
        checksumLink.href = checksums.browser_download_url;
        checksumLink.hidden = false;
      }

      bindApkCard("arm64", arm64, releasePageUrl);
      bindApkCard("armv7", armv7, releasePageUrl);
      bindApkCard("universal", universal, releasePageUrl);

      if (heroPrimaryBtn && arm64 && arm64.browser_download_url) {
        heroPrimaryBtn.href = arm64.browser_download_url;
        heroPrimaryBtn.textContent = `下载 ${release.tag_name} (arm64-v8a)`;
      }
    } catch (_) {
      if (badgeEl) badgeEl.textContent = "GitHub Releases";
      if (dateEl) {
        dateEl.textContent = "可前往 GitHub Releases 页面获取最新签名 APK";
      }
      bindApkCard("arm64", null, RELEASES_PAGE);
      bindApkCard("armv7", null, RELEASES_PAGE);
      bindApkCard("universal", null, RELEASES_PAGE);
    }
  }

  loadLatestRelease();
})();
