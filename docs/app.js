(() => {
  "use strict";

  const REPO = "Mokidor/AtelierP";
  const RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;
  const RELEASES_PAGE = `https://github.com/${REPO}/releases`;
  const THEME_STORAGE_KEY = "atelierp-theme";

  const root = document.documentElement;
  const siteNav = document.getElementById("site-nav");

  /* ========================================================================
     1. Dual Theme Management (:root light + html.dark)
     ======================================================================== */

  const themeSwitches = [
    document.getElementById("theme-switch"),
    document.getElementById("mobile-theme-switch"),
  ].filter(Boolean);

  function isDarkTheme() {
    return root.classList.contains("dark");
  }

  function syncThemeSwitches() {
    const dark = isDarkTheme();
    themeSwitches.forEach((btn) => {
      btn.setAttribute("aria-checked", dark ? "true" : "false");
      btn.setAttribute("aria-label", dark ? "切换到浅色主题" : "切换到深色主题");
    });
  }

  function setTheme(theme, persist) {
    const dark = theme === "dark";
    root.classList.toggle("dark", dark);
    syncThemeSwitches();
    if (persist) {
      try {
        localStorage.setItem(THEME_STORAGE_KEY, dark ? "dark" : "light");
      } catch (_) {
        // Ignore storage errors in restricted environments
      }
    }
  }

  syncThemeSwitches();

  themeSwitches.forEach((btn) => {
    btn.addEventListener("click", () => {
      setTheme(isDarkTheme() ? "light" : "dark", true);
    });
  });

  if (window.matchMedia) {
    const mediaQuery = window.matchMedia("(prefers-color-scheme: dark)");
    const handleSystemThemeChange = (event) => {
      try {
        if (!localStorage.getItem(THEME_STORAGE_KEY)) {
          setTheme(event.matches ? "dark" : "light", false);
        }
      } catch (_) {
        setTheme(event.matches ? "dark" : "light", false);
      }
    };
    if (typeof mediaQuery.addEventListener === "function") {
      mediaQuery.addEventListener("change", handleSystemThemeChange);
    }
  }

  /* ========================================================================
     2. Sticky Frosted-Glass Navbar & Active Section Highlight
     ======================================================================== */

  function updateNavScrollState() {
    if (!siteNav) return;
    siteNav.classList.toggle("is-scrolled", window.scrollY > 8);
  }

  updateNavScrollState();
  window.addEventListener("scroll", updateNavScrollState, { passive: true });

  const navSectionLinks = Array.from(document.querySelectorAll("[data-nav-section]"));
  const trackedSections = navSectionLinks
    .map((link) => {
      const id = link.getAttribute("data-nav-section");
      const el = id ? document.getElementById(id) : null;
      return el ? { id, el, link } : null;
    })
    .filter(Boolean);

  if ("IntersectionObserver" in window && trackedSections.length > 0) {
    const visibleMap = new Map();
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          visibleMap.set(entry.target.id, entry.isIntersecting ? entry.intersectionRatio : 0);
        });
        let bestId = "";
        let bestRatio = 0;
        trackedSections.forEach(({ id }) => {
          const ratio = visibleMap.get(id) || 0;
          if (ratio > bestRatio) {
            bestRatio = ratio;
            bestId = id;
          }
        });
        navSectionLinks.forEach((link) => {
          link.classList.toggle("is-active", link.getAttribute("data-nav-section") === bestId);
        });
      },
      { rootMargin: "-20% 0px -55% 0px", threshold: [0, 0.25, 0.5] }
    );
    trackedSections.forEach(({ el }) => observer.observe(el));
  }

  /* ========================================================================
     3. Mobile Navigation Drawer
     ======================================================================== */

  const mobileMenuBtn = document.getElementById("mobile-menu-btn");
  const mobileDrawer = document.getElementById("mobile-drawer");

  function setDrawerOpen(open) {
    if (!mobileMenuBtn || !mobileDrawer) return;
    mobileDrawer.classList.toggle("is-open", open);
    mobileDrawer.setAttribute("aria-hidden", open ? "false" : "true");
    mobileMenuBtn.setAttribute("aria-expanded", open ? "true" : "false");
    mobileMenuBtn.setAttribute("aria-label", open ? "收起导航菜单" : "展开导航菜单");
    document.body.classList.toggle("drawer-open", open);
    if (siteNav) {
      siteNav.classList.toggle("is-drawer-open", open);
    }
  }

  if (mobileMenuBtn && mobileDrawer) {
    mobileMenuBtn.addEventListener("click", () => {
      const next = !mobileDrawer.classList.contains("is-open");
      setDrawerOpen(next);
    });

    mobileDrawer.querySelectorAll("[data-drawer-link]").forEach((link) => {
      link.addEventListener("click", () => setDrawerOpen(false));
    });

    window.addEventListener("resize", () => {
      if (window.innerWidth > 760 && mobileDrawer.classList.contains("is-open")) {
        setDrawerOpen(false);
      }
    });
  }

  /* ========================================================================
     4. Architecture Guide Tabs & 1-Click Copy Code Buttons
     ======================================================================== */

  const guideTabs = Array.from(document.querySelectorAll("[data-guide-tab]"));
  const guidePanels = Array.from(document.querySelectorAll("[data-guide-panel]"));

  function activateGuideTab(tabName) {
    if (!tabName) return;
    guideTabs.forEach((tab) => {
      const active = tab.getAttribute("data-guide-tab") === tabName;
      tab.classList.toggle("is-active", active);
      tab.setAttribute("aria-selected", active ? "true" : "false");
    });
    guidePanels.forEach((panel) => {
      const active = panel.getAttribute("data-guide-panel") === tabName;
      panel.classList.toggle("is-active", active);
    });
  }

  guideTabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      activateGuideTab(tab.getAttribute("data-guide-tab"));
    });
  });

  document.querySelectorAll("[data-copy-btn]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const code = btn.parentElement?.querySelector("code")?.textContent || "";
      const text = code.trim();
      if (!text) return;

      let copied = false;
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          await navigator.clipboard.writeText(text);
          copied = true;
        }
      } catch (_) {
        copied = false;
      }

      if (!copied) {
        try {
          const area = document.createElement("textarea");
          area.value = text;
          area.setAttribute("readonly", "");
          area.style.position = "fixed";
          area.style.opacity = "0";
          document.body.appendChild(area);
          area.select();
          copied = document.execCommand("copy");
          document.body.removeChild(area);
        } catch (_) {
          copied = false;
        }
      }

      const prev = btn.textContent;
      btn.textContent = copied ? "已复制" : "复制失败";
      btn.classList.toggle("is-copied", copied);
      window.setTimeout(() => {
        btn.textContent = prev || "复制";
        btn.classList.remove("is-copied");
      }, 1600);
    });
  });

  /* ========================================================================
     5. Live GitHub Releases API Integration
     ======================================================================== */

  function formatBytes(bytes) {
    if (!Number.isFinite(bytes) || bytes <= 0) return "";
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(1)} MB`;
  }

  function formatDate(iso) {
    if (!iso) return "";
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) return "";
    return date.toISOString().slice(0, 10);
  }

  function bindApkCard(key, asset, fallbackUrl) {
    const link = document.getElementById(`apk-link-${key}`);
    const info = document.getElementById(`apk-info-${key}`);
    if (!link || !info) return;

    if (asset && asset.browser_download_url) {
      const sizeLabel = formatBytes(asset.size);
      link.href = asset.browser_download_url;
      link.textContent = sizeLabel ? `直接下载 (${sizeLabel})` : "直接下载 APK";
      info.textContent = asset.name;
    } else {
      link.href = fallbackUrl;
      link.textContent = "前往 Releases 下载";
      info.textContent = "可前往 GitHub Releases 获取对应架构包";
    }
  }

  async function loadLatestRelease() {
    const heroVersion = document.getElementById("hero-release-version");
    const heroReleaseLink = document.getElementById("hero-release-link");
    const heroDownloadCta = document.getElementById("hero-download-cta");
    const badgeEl = document.getElementById("release-version-badge");
    const dateEl = document.getElementById("release-date-text");
    const manifestLink = document.getElementById("release-manifest-link");
    const checksumLink = document.getElementById("release-checksum-link");

    try {
      const response = await fetch(RELEASE_API, {
        headers: { Accept: "application/vnd.github+json" },
      });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }

      const release = await response.json();
      const assets = Array.isArray(release.assets) ? release.assets : [];
      const tag = release.tag_name || "Latest";
      const releasePageUrl = release.html_url || RELEASES_PAGE;

      const arm64 = assets.find((a) => /arm64-v8a.*\.apk$/i.test(a.name));
      const armv7 = assets.find((a) => /armeabi-v7a.*\.apk$/i.test(a.name));
      const universal = assets.find((a) => /universal.*\.apk$/i.test(a.name));
      const manifestAsset = assets.find((a) => /^release-manifest\.json$/i.test(a.name));
      const checksumAsset = assets.find((a) => /^SHA256SUMS\.txt$/i.test(a.name));

      if (heroVersion) {
        heroVersion.textContent = `最新正式版 ${tag}`;
      }
      if (heroReleaseLink) {
        heroReleaseLink.href = "#downloads";
      }
      if (heroDownloadCta) {
        heroDownloadCta.setAttribute("data-latest-tag", tag);
      }

      if (badgeEl) {
        badgeEl.textContent = tag;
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
      if (checksumLink && checksumAsset && checksumAsset.browser_download_url) {
        checksumLink.href = checksumAsset.browser_download_url;
        checksumLink.hidden = false;
      }

      bindApkCard("arm64", arm64, releasePageUrl);
      bindApkCard("armv7", armv7, releasePageUrl);
      bindApkCard("universal", universal, releasePageUrl);
    } catch (_) {
      if (heroVersion) {
        heroVersion.textContent = "GitHub Releases 正式版";
      }
      if (badgeEl) {
        badgeEl.textContent = "GitHub Releases";
      }
      if (dateEl) {
        dateEl.textContent = "点击下方按钮前往 GitHub Releases 获取最新签名 APK";
      }
      bindApkCard("arm64", null, RELEASES_PAGE);
      bindApkCard("armv7", null, RELEASES_PAGE);
      bindApkCard("universal", null, RELEASES_PAGE);
    }
  }

  loadLatestRelease();

  /* ========================================================================
     6. Interactive Local Search Modal (Ctrl+K / ⌘K)
     ======================================================================== */

  const searchShortcutKbd = document.getElementById("search-shortcut-kbd");
  const isApplePlatform = /Mac|iPhone|iPad|iPod/i.test(
    navigator.platform || navigator.userAgent || ""
  );
  if (searchShortcutKbd && isApplePlatform) {
    searchShortcutKbd.textContent = "⌘ K";
  }

  const SEARCH_INDEX = [
    {
      id: "apk-arm64",
      section: "快速下载 · APK",
      title: "arm64-v8a 签名 Release APK（64 位推荐）",
      desc: "适配绝大多数现代 64 位 ARM 安卓手机与平板，体积最精简，应用内自动更新优先匹配。",
      keywords: "download apk arm64 64位 下载 安装包 release",
      targetId: "apk-card-arm64",
      featured: true,
    },
    {
      id: "apk-armv7",
      section: "快速下载 · APK",
      title: "armeabi-v7a 与 universal ARM 通用安装包",
      desc: "支持 32 位 ARM 设备及双 ARM 通用包，构建与 CI 阶段双重剔除 x86 / x86_64。",
      keywords: "armeabi-v7a universal 32位 abi x86 sha256sums release-manifest.json",
      targetId: "downloads",
    },
    {
      id: "library-showcase",
      section: "核心展示 · LIBRARY",
      title: "离线提示词画室、二进制 PNG 解析与精细删除",
      desc: "Room v1→v2 无损升级、SQL 轻量投影、tEXt/iTXt/zTXt 块解析、长按多选批量删与 4 级防重冲突弹窗。",
      keywords: "library room v2 coil png text itxt ztxt 4级防重 批量删除 工作流 fingerprint",
      targetId: "showcase-library",
      featured: true,
    },
    {
      id: "workbench-showcase",
      section: "核心展示 · WORKBENCH",
      title: "5 模式 ComfyUI 工作台与 8 类依赖自动同步",
      desc: "内置 Z-Image-Turbo、FLUX Krea、SDXL、通用 DiT 与自定义 API 模板，4 级直链解析一键补齐缺失依赖。",
      keywords: "comfyui workbench studio z-image-turbo flux krea sdxl dit custom template workmanager 8类依赖 原样复刻",
      targetId: "showcase-workbench",
      featured: true,
    },
    {
      id: "discovery-showcase",
      section: "核心展示 · DISCOVERY",
      title: "动态发现榜、智能搜图语法与跨榜联动",
      desc: "动态同步热门底模与标签，支持 @作者 / #模型ID、Workflows + ComfyWorkflows 双类型与多页游标回填。",
      keywords: "discover 发现榜 动态底模 moss flux.2 zimageturbo anima @author #modelId comfyworkflows workflows 仅未收录 nsfw 多页回填",
      targetId: "showcase-discovery",
      featured: true,
    },
    {
      id: "new-arch-routing",
      section: "架构指南 · 目录路由",
      title: "新架构 ComfyUI 模型目录自动路由（MOSS / Krea 2 / Flux.2 / Wan / LTXV）",
      desc: "自动分流至 diffusion_models（MOSS/Krea 2/Flux.2/ZImageTurbo/Anima/Qwen/Wan/LTXV）、text_encoders 与 clip_vision。",
      keywords: "moss krea 2 flux.2 zimageturbo anima qwen wan ltxv chroma hidream lumina diffusion_models text_encoders clip_vision siglip umt5 t5xxl",
      targetId: "guide-panel-routing",
      guideTab: "routing",
      featured: true,
    },
    {
      id: "search-syntax",
      section: "架构指南 · 搜索语法",
      title: "@作者 与 #模型ID 智能搜索语法（自动省略周期限制）",
      desc: "输入 @用户名 按作者检索，输入 #数字 或 model:数字 精准定位模型作品与 ComfyWorkflows。",
      keywords: "@author @作者 #modelId model: 语法 过滤 搜索 跨榜联动",
      targetId: "guide-panel-routing",
      guideTab: "routing",
    },
    {
      id: "custom-template",
      section: "架构指南 · 5 模式管线",
      title: "自定义 ComfyUI API 模板与 12 项占位符",
      desc: "支持 {{POSITIVE}}、{{NEGATIVE}}、{{SEED}}、{{WIDTH}}、{{HEIGHT}} 等 12 项占位符，拦截 UI 导出格式并指纹防重。",
      keywords: "custom_template placeholder 占位符 z_image_turbo flux_krea anime_sdxl generic_dit websocket",
      targetId: "guide-panel-routing",
      guideTab: "routing",
    },
    {
      id: "smart-updater",
      section: "自动更新 · UPDATER",
      title: "应用内代理/VPN 直连与国内 CDN 智能自动更新",
      desc: "自动检测 VPN 与系统代理，无代理切换可配置国内 CDN 前缀（8 秒故障转移）并强制 SHA-256 校验。",
      keywords: "updater 自动更新 vpn proxy 代理 cdn sha-256 release-manifest.json fileprovider",
      targetId: "updater-note",
    },
    {
      id: "quickstart-guide",
      section: "架构指南 · 快速上手",
      title: "零硬编码首次配置与 Android Keystore 加密存储",
      desc: "不内置任何外部站点或服务器地址，凭据经 EncryptedSharedPreferences 加密且设置 allowBackup=false。",
      keywords: "quickstart 上手 零硬编码 keystore encryptedsharedpreferences allowbackup nsfw 隐藏",
      targetId: "guide-panel-quickstart",
      guideTab: "quickstart",
    },
    {
      id: "local-build",
      section: "架构指南 · 构建与签名",
      title: "本地 Gradle 构建与 keystore.properties 发布签名",
      desc: "使用 JDK 21 + Android SDK 35 运行 ./gradlew test assembleDebug 或 assembleRelease，以及 GitHub Actions 4 项 Secrets。",
      keywords: "build gradlew assembledebug assemblerelease keystore.properties android_keystore_base64 secrets ci",
      targetId: "guide-panel-build",
      guideTab: "build",
    },
    {
      id: "faq-item-zero",
      section: "常见问题 · FAQ",
      title: "为什么安装后没有内置发现站点或 ComfyUI 服务器？",
      desc: "坚持零硬编码红线，由用户自主配置发现源与服务器并本地加密存储。",
      keywords: "faq 零硬编码 为什么 没有内置 站点 服务器 安全",
      targetId: "faq-zero-hardcoding",
      faqId: "faq-zero-hardcoding",
    },
    {
      id: "faq-item-abi",
      section: "常见问题 · FAQ",
      title: "arm64-v8a、armeabi-v7a 与 universal 应该怎么选？",
      desc: "现代 64 位手机选 arm64-v8a，32 位设备选 armeabi-v7a，不确定选 universal。",
      keywords: "faq abi 架构 选择 怎么选 arm64 armv7 universal",
      targetId: "faq-abi",
      faqId: "faq-abi",
    },
    {
      id: "faq-item-updater",
      section: "常见问题 · FAQ",
      title: "无代理环境下如何完成应用内自动更新？",
      desc: "自动识别代理与国内 CDN 前缀，8 秒多节点故障转移并校验 SHA-256。",
      keywords: "faq 无代理 国内 cdn 更新 失败 下载加速",
      targetId: "faq-updater",
      faqId: "faq-updater",
    },
    {
      id: "faq-item-deps",
      section: "常见问题 · FAQ",
      title: "ComfyUI 工作流缺失新架构底模或文本编码器怎么办？",
      desc: "自动提取 8 类依赖并按 4 级解析引擎补齐，路由至 diffusion_models / text_encoders / clip_vision。",
      keywords: "faq 缺失 模型 依赖 补齐 编码器 vae lora",
      targetId: "faq-deps",
      faqId: "faq-deps",
    },
    {
      id: "faq-item-syntax",
      section: "常见问题 · FAQ",
      title: "发现榜的 @作者 和 #模型ID 搜索语法如何使用？",
      desc: "输入 @用户名 或 #数字 / model:数字，自动取消时间窗口限制并支持双工作流筛选。",
      keywords: "faq 搜索语法 @ # modelId 使用方法",
      targetId: "faq-syntax",
      faqId: "faq-syntax",
    },
    {
      id: "faq-item-license",
      section: "常见问题 · FAQ",
      title: "MIT + NO CLAUDE License（MITNC-1.0）协议说明",
      desc: "SPDX 标识 LicenseRef-MITNC-1.0，遵循 MIT 开放授权并保留第 2 条排除条款。",
      keywords: "faq license 开源协议 mitnc-1.0 mit 版权",
      targetId: "faq-license",
      faqId: "faq-license",
    },
  ];

  const searchModal = document.getElementById("search-modal");
  const searchInput = document.getElementById("search-input");
  const searchClearBtn = document.getElementById("search-clear-btn");
  const searchCloseBtn = document.getElementById("search-close-btn");
  const searchStatus = document.getElementById("search-status");
  const searchResults = document.getElementById("search-results");
  const navSearchBtn = document.getElementById("nav-search-btn");
  const mobileSearchBtn = document.getElementById("mobile-search-btn");

  let activeIndex = 0;
  let currentMatches = [];
  let lastTriggerEl = null;

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function escapeRegex(str) {
    return str.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  }

  function highlightText(text, tokens) {
    const safe = escapeHtml(text);
    if (!tokens || tokens.length === 0) return safe;
    const validTokens = tokens.filter((t) => t.length > 0).map(escapeRegex);
    if (validTokens.length === 0) return safe;
    const pattern = new RegExp(`(${validTokens.join("|")})`, "gi");
    return safe.replace(pattern, "<mark>$1</mark>");
  }

  function isSubsequence(needle, haystack) {
    let i = 0;
    for (let j = 0; j < haystack.length && i < needle.length; j += 1) {
      if (haystack[j] === needle[i]) i += 1;
    }
    return i === needle.length;
  }

  function scoreItem(item, rawQuery, tokens) {
    const title = item.title.toLowerCase();
    const section = item.section.toLowerCase();
    const desc = item.desc.toLowerCase();
    const keywords = item.keywords.toLowerCase();
    const words = `${title} ${section} ${keywords}`
      .split(/[\s/·，、（）()]+/)
      .filter(Boolean);

    let score = 0;
    if (title.includes(rawQuery)) score += 60;
    if (keywords.includes(rawQuery)) score += 40;
    if (desc.includes(rawQuery)) score += 25;

    for (const token of tokens) {
      if (title.includes(token)) {
        score += 24;
      } else if (keywords.includes(token)) {
        score += 16;
      } else if (section.includes(token)) {
        score += 12;
      } else if (desc.includes(token)) {
        score += 10;
      } else if (
        token.length >= 3 &&
        words.some((w) => w.length <= token.length + 5 && isSubsequence(token, w))
      ) {
        score += 4;
      } else {
        return 0;
      }
    }
    return score;
  }

  function updateActiveResult(nextIndex, shouldScroll) {
    if (currentMatches.length === 0) {
      activeIndex = -1;
      return;
    }
    activeIndex = (nextIndex + currentMatches.length) % currentMatches.length;
    const rows = searchResults ? Array.from(searchResults.querySelectorAll(".search-result-item")) : [];
    rows.forEach((row, idx) => {
      const active = idx === activeIndex;
      row.classList.toggle("is-active", active);
      row.setAttribute("aria-selected", active ? "true" : "false");
      if (active && shouldScroll) {
        row.scrollIntoView({ block: "nearest" });
      }
    });
  }

  function jumpToSearchItem(item) {
    if (!item) return;
    closeSearchModal(false);
    setDrawerOpen(false);

    if (item.guideTab) {
      activateGuideTab(item.guideTab);
    }
    if (item.faqId) {
      const faqEl = document.getElementById(item.faqId);
      if (faqEl && faqEl.tagName === "DETAILS") {
        faqEl.open = true;
      }
    }

    const target = item.targetId ? document.getElementById(item.targetId) : null;
    if (target) {
      target.scrollIntoView({ behavior: "smooth", block: "center" });
      target.classList.remove("target-flash");
      // Force reflow so rapid consecutive jumps re-trigger the subtle highlight
      void target.offsetWidth;
      target.classList.add("target-flash");
      window.setTimeout(() => {
        target.classList.remove("target-flash");
      }, 1300);
    }
  }

  function renderSearchResults(rawValue) {
    if (!searchResults || !searchStatus) return;

    const trimmed = rawValue.trim();
    const queryLower = trimmed.toLowerCase();
    const tokens = queryLower.split(/\s+/).filter(Boolean);

    if (searchClearBtn) {
      searchClearBtn.hidden = trimmed.length === 0;
    }

    if (trimmed.length === 0) {
      currentMatches = SEARCH_INDEX.filter((item) => item.featured);
      searchStatus.textContent = "推荐直达 · 输入关键词可检索全部功能、语法与 FAQ";
    } else {
      currentMatches = SEARCH_INDEX.map((item) => ({
        item,
        score: scoreItem(item, queryLower, tokens),
      }))
        .filter((entry) => entry.score > 0)
        .sort((a, b) => b.score - a.score)
        .map((entry) => entry.item);

      searchStatus.textContent =
        currentMatches.length > 0
          ? `找到 ${currentMatches.length} 条匹配结果`
          : `未找到与「${trimmed}」相关的内容`;
    }

    searchResults.innerHTML = "";

    if (currentMatches.length === 0) {
      const empty = document.createElement("li");
      empty.className = "search-empty";
      empty.textContent = "试试搜索：arm64、MOSS、Z-Image-Turbo、@作者、CDN 或 MITNC-1.0";
      searchResults.appendChild(empty);
      activeIndex = -1;
      return;
    }

    currentMatches.forEach((item, index) => {
      const li = document.createElement("li");
      li.className = "search-result-item";
      li.setAttribute("role", "option");
      li.setAttribute("aria-selected", index === 0 ? "true" : "false");

      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "search-result-btn";
      btn.innerHTML =
        `<div class="search-result-top"><span class="search-result-crumb">${escapeHtml(item.section)}</span></div>` +
        `<div class="search-result-title">${highlightText(item.title, tokens)}</div>` +
        `<div class="search-result-desc">${highlightText(item.desc, tokens)}</div>`;

      btn.addEventListener("mouseenter", () => updateActiveResult(index, false));
      btn.addEventListener("click", () => jumpToSearchItem(item));

      li.appendChild(btn);
      searchResults.appendChild(li);
    });

    updateActiveResult(0, false);
  }

  function isSearchOpen() {
    return Boolean(searchModal && !searchModal.hidden);
  }

  function openSearchModal(triggerEl) {
    if (!searchModal || !searchInput) return;
    lastTriggerEl = triggerEl || document.activeElement;
    setDrawerOpen(false);
    searchModal.hidden = false;
    document.body.classList.add("modal-open");
    renderSearchResults(searchInput.value);
    window.requestAnimationFrame(() => {
      searchInput.focus();
      searchInput.select();
    });
  }

  function closeSearchModal(restoreFocus) {
    if (!searchModal) return;
    searchModal.hidden = true;
    document.body.classList.remove("modal-open");
    if (restoreFocus && lastTriggerEl && typeof lastTriggerEl.focus === "function") {
      lastTriggerEl.focus();
    }
  }

  if (navSearchBtn) {
    navSearchBtn.addEventListener("click", () => openSearchModal(navSearchBtn));
  }
  if (mobileSearchBtn) {
    mobileSearchBtn.addEventListener("click", () => openSearchModal(mobileSearchBtn));
  }
  if (searchCloseBtn) {
    searchCloseBtn.addEventListener("click", () => closeSearchModal(true));
  }
  if (searchClearBtn && searchInput) {
    searchClearBtn.addEventListener("click", () => {
      searchInput.value = "";
      renderSearchResults("");
      searchInput.focus();
    });
  }
  if (searchModal) {
    searchModal.addEventListener("click", (event) => {
      if (event.target === searchModal) {
        closeSearchModal(true);
      }
    });
  }
  if (searchInput) {
    searchInput.addEventListener("input", () => {
      renderSearchResults(searchInput.value);
    });
  }

  document.addEventListener("keydown", (event) => {
    const key = event.key;

    if ((event.ctrlKey || event.metaKey) && key.toLowerCase() === "k") {
      event.preventDefault();
      if (isSearchOpen()) {
        closeSearchModal(true);
      } else {
        openSearchModal(navSearchBtn);
      }
      return;
    }

    if (
      key === "/" &&
      !isSearchOpen() &&
      !event.ctrlKey &&
      !event.metaKey &&
      !event.altKey &&
      !/^(INPUT|TEXTAREA|SELECT)$/i.test(document.activeElement?.tagName || "") &&
      !document.activeElement?.isContentEditable
    ) {
      event.preventDefault();
      openSearchModal(navSearchBtn);
      return;
    }

    if (key === "Escape") {
      if (isSearchOpen()) {
        event.preventDefault();
        closeSearchModal(true);
      } else if (mobileDrawer && mobileDrawer.classList.contains("is-open")) {
        event.preventDefault();
        setDrawerOpen(false);
        mobileMenuBtn?.focus();
      }
      return;
    }

    if (!isSearchOpen()) return;

    if (key === "ArrowDown") {
      event.preventDefault();
      updateActiveResult(activeIndex + 1, true);
    } else if (key === "ArrowUp") {
      event.preventDefault();
      updateActiveResult(activeIndex - 1, true);
    } else if (key === "Enter" && activeIndex >= 0 && currentMatches[activeIndex]) {
      event.preventDefault();
      jumpToSearchItem(currentMatches[activeIndex]);
    }
  });
})();
