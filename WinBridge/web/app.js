(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);

  let state = null;
  let tokenVisible = false;
  let toastTimer = null;
  let pollTimer = null;
  let funnelApprovalUrl = null;
  let updateDismissed = false;

  // 主题初始化（跟随系统，支持手动切换）
  function initTheme() {
    const saved = localStorage.getItem("gr_theme");
    const prefersLight = window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches;
    const theme = saved || (prefersLight ? "light" : "dark");
    applyTheme(theme);
  }

  function applyTheme(theme) {
    document.documentElement.setAttribute("data-theme", theme);
    const icon = $("themeIcon");
    if (icon) {
      icon.innerHTML = theme === "light"
        ? '<circle cx="10" cy="10" r="3.4" stroke="currentColor" stroke-width="1.6"/><path d="M10 2.5v2M10 15.5v2M2.5 10h2M15.5 10h2M4.7 4.7l1.4 1.4M13.9 13.9l1.4 1.4M15.3 4.7l-1.4 1.4M6.1 13.9l-1.4 1.4" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/>'
        : '<path d="M15.8 12.6A6.5 6.5 0 017.4 4.2a6.8 6.8 0 108.4 8.4z" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>';
    }
  }

  function showToast(msg) {
    const el = $("toast");
    if (!el) return;
    el.textContent = msg;
    el.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove("show"), 2600);
  }

  async function copyText(text, successMsg = "已复制到剪贴板") {
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      showToast(successMsg);
    } catch {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      document.body.removeChild(ta);
      showToast(successMsg);
    }
  }

  async function apiGet(url) {
    const res = await fetch(url, { cache: "no-store" });
    return res.json();
  }

  async function apiPost(url, body = {}) {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    return res.json();
  }

  function maskToken(tok) {
    if (!tok) return "—";
    if (tokenVisible) return tok;
    if (tok.length <= 8) return "••••••••";
    return tok.slice(0, 4) + "••••••••••••" + tok.slice(-4);
  }

  function renderStatus(data) {
    state = data;

    // 版本与开源链接
    $("versionBadge").textContent = `v${data.version || "1.0.0"}`;
    if (data.githubRepo) {
      $("githubFooterLink").href = `https://github.com/${data.githubRepo}`;
    }

    // 1. 反重力客户端连接状态
    const ag = data.antigravity || {};
    const agDot = $("agDot");
    const openAgBtn = $("openAgBtn");
    if (ag.online) {
      agDot.className = "dot ok";
      const runningText = ` · ${ag.runningConversations || 0} 个任务进行中`;
      $("agStatusTitle").textContent = `已连接 Antigravity ${ag.version || ""}${runningText}`;
      $("agStatusDesc").textContent = "现在用手机或手表打开 GravityRemote，即可实时发送指令、查看对话与使用统计。";
      openAgBtn.classList.add("hidden");
    } else {
      agDot.className = "dot warn";
      $("agStatusTitle").textContent = "等待反重力客户端启动";
      $("agStatusDesc").textContent = ag.appInstalled
        ? "请先打开电脑上的反重力客户端，启动后此处会自动完成连通。"
        : "未检测到反重力客户端运行，请确认已安装并打开反重力。";
      openAgBtn.classList.toggle("hidden", !ag.appInstalled);
    }

    // 后台自启状态
    const la = data.launchAgent || {};
    const laBtn = $("launchAgentBtn");
    const laDot = $("launchAgentDot");
    if (la.installed && la.loaded) {
      laDot.className = "mini-dot ok";
      $("launchAgentLabel").textContent = "已开启登录自启";
      laBtn.dataset.installed = "1";
    } else {
      laDot.className = "mini-dot";
      $("launchAgentLabel").textContent = "启用登录自启";
      laBtn.dataset.installed = "0";
    }

    $("hostNameVal").textContent = data.hostname || "我的电脑";
    $("sleepVal").textContent = data.preventSleepActive ? "已开启（锁屏不断连）" : "未开启";
    $("portVal").textContent = String(data.port || 8765);

    // 2. 局域网直连板块
    const lan = data.lan || {};
    $("lanUrlVal").textContent = lan.url || "—";
    $("tokenVal").textContent = maskToken(lan.token || "");
    $("toggleTokenBtn").textContent = tokenVisible ? "隐藏" : "显示";
    const lanChip = $("lanStateChip");
    if (lan.bonjourActive) {
      lanChip.className = "state-chip ok";
      lanChip.textContent = "自动发现已开启";
    } else {
      lanChip.className = "state-chip neutral";
      lanChip.textContent = lan.ip === "127.0.0.1" ? "等待局域网连接" : "仅支持手动配对";
    }
    $("qrContainer").innerHTML = lan.qrSvg || "配对码过长，请复制配对码";

    // 3. 外网远程访问板块
    renderRemotePanel(data.remote || {});
  }

  function renderRemotePanel(remote) {
    const apps = (remote.proxyApps || []).join("、");
    $("proxyNotice").textContent = apps ? "检测到 " + apps + "，请检查分流设置"
      : remote.proxyDetected ? "检测到系统代理，请检查分流设置" : "使用 Clash Verge、v2rayN 或 Shadowrocket 时";
    const chip = $("remoteStateChip");
    const title = $("remoteStageTitle");
    const desc = $("remoteStageDesc");
    const actions = $("remoteStageActions");
    const urlBlock = $("remoteUrlBlock");
    const customInput = $("customUrlInput");

    if (document.activeElement !== customInput) {
      customInput.value = remote.customPublicUrl || "";
    }

    actions.innerHTML = "";

    const addBtn = (label, cls, onClick, href = null) => {
      const el = document.createElement(href ? "a" : "button");
      el.className = cls;
      el.textContent = label;
      if (href) {
        el.href = href;
        el.target = "_blank";
        el.rel = "noopener noreferrer";
      } else {
        el.type = "button";
        el.addEventListener("click", onClick);
      }
      actions.appendChild(el);
      return el;
    };

    if (remote.stage === "ready") {
      chip.className = "state-chip ok";
      chip.textContent = "外网已连通";
      title.textContent = "Tailscale 外网加密转发已开启";
      desc.textContent = "出门切换 5G 或任意 Wi-Fi 时，手机和手表无需安装 Tailscale 即可直接加密连回这台电脑。";
      urlBlock.classList.remove("hidden");
      $("remoteUrlVal").textContent = remote.effectivePublicUrl || "—";
      addBtn("关闭外网转发", "ghost-btn compact", handleDisableFunnel);
    } else if (remote.stage === "custom_ready") {
      chip.className = "state-chip ok";
      chip.textContent = "自定义外网已配置";
      title.textContent = "已启用自定义外网地址";
      desc.textContent = "已使用你配置的外网 HTTPS 地址，手机在局域网连接过一次后会自动同步该地址。";
      urlBlock.classList.remove("hidden");
      $("remoteUrlVal").textContent = remote.effectivePublicUrl || "—";
      if (remote.installed && remote.loggedIn) {
        addBtn("改用 Tailscale 一键开启", "secondary-btn compact", handleEnableFunnel);
      }
    } else if (remote.stage === "not_installed") {
      chip.className = "state-chip warn";
      chip.textContent = "需安装 Tailscale";
      title.textContent = "第 1 步：在电脑端安装 Tailscale";
      desc.textContent = "只需在这台 Windows 电脑上免费安装并登录 Tailscale，手机和 Apple Watch 均无需安装，也不会占用手机代理槽位。";
      urlBlock.classList.add("hidden");
      addBtn("下载 Tailscale（Windows 版）", "primary-btn compact", null, remote.downloadUrl || "https://tailscale.com/download/windows");
      addBtn("复制 WinGet 安装命令", "secondary-btn compact", () => {
        copyText("winget install --id Tailscale.Tailscale -e", "已复制安装命令，可粘贴到终端运行");
      });
    } else if (remote.stage === "need_login") {
      chip.className = "state-chip warn";
      chip.textContent = "等待登录";
      title.textContent = "第 2 步：打开并登录 Tailscale";
      desc.textContent = "已检测到电脑安装了 Tailscale，请先在任务栏通知区域启动并登录你的账号，登录完成后点击「重新检测」。";
      urlBlock.classList.add("hidden");
      addBtn("打开 Tailscale", "primary-btn compact", handleOpenTailscale);
      addBtn("我已登录，重新检测", "secondary-btn compact", () => refreshStatus(true));
    } else {
      chip.className = "state-chip warn";
      chip.textContent = "待开启转发";
      title.textContent = "第 3 步：一键开启外网加密转发";
      desc.textContent = funnelApprovalUrl
        ? "首次使用需在 Tailscale 网页后台点一次「Enable Funnel」授权，授权完成后回来点「重新检测」即可自动接通。"
        : "Tailscale 已在线，点击下方按钮自动分配空闲 HTTPS 端口开启外网转发（不会覆盖电脑上已有的其他转发端口）。";
      urlBlock.classList.add("hidden");
      if (funnelApprovalUrl) {
        addBtn("前往 Tailscale 开启权限", "primary-btn compact", null, funnelApprovalUrl);
        addBtn("已授权，重新检测", "secondary-btn compact", async () => {
          funnelApprovalUrl = null;
          await handleEnableFunnel();
        });
      } else {
        addBtn("一键开启外网转发", "primary-btn compact", handleEnableFunnel);
      }
    }
  }

  async function refreshStatus(manual = false) {
    try {
      const data = await apiGet("/local/api/status");
      renderStatus(data);
      if (manual) showToast("状态已刷新");
    } catch {
      if (manual) showToast("刷新失败，请确认本机服务仍在运行");
    }
  }

  async function handleOpenAntigravity() {
    const res = await apiPost("/local/api/open-antigravity");
    showToast(res.message || "正在打开反重力客户端…");
    setTimeout(() => refreshStatus(false), 2500);
  }

  async function handleOpenTailscale() {
    const res = await apiPost("/local/api/tailscale/open");
    showToast(res.message || "已打开 Tailscale");
  }

  async function handleEnableFunnel() {
    const btn = $("remoteStageActions").querySelector("button");
    if (btn) {
      btn.disabled = true;
      btn.textContent = "正在开启转发…";
    }
    const res = await apiPost("/local/api/tailscale/enable-funnel");
    if (res.ok) {
      funnelApprovalUrl = null;
      showToast(res.message || "外网转发已开启");
    } else if (res.error === "funnel_approval_required" && res.approvalUrl) {
      funnelApprovalUrl = res.approvalUrl;
      showToast("请在 Tailscale 网页完成一次授权");
    } else {
      showToast(res.message || "开启失败，请稍后重试");
    }
    await refreshStatus(false);
  }

  async function handleDisableFunnel() {
    if (!confirm("关闭后，手机出门时将无法通过外网连回这台电脑（局域网不受影响）。确认关闭吗？")) {
      return;
    }
    const res = await apiPost("/local/api/tailscale/disable-funnel");
    showToast(res.message || "已关闭外网转发");
    await refreshStatus(false);
  }

  async function handleToggleLaunchAgent() {
    const btn = $("launchAgentBtn");
    const isInstalled = btn.dataset.installed === "1";
    const action = isInstalled ? "uninstall" : "install";
    if (isInstalled && !confirm("关闭登录自启后，重启电脑时需要手动再次启动控制台。确认关闭吗？")) {
      return;
    }
    btn.disabled = true;
    const res = await apiPost(`/local/api/service/${action}`);
    btn.disabled = false;
    showToast(res.message || (res.ok ? "设置已更新" : "操作失败"));
    await refreshStatus(false);
  }

  async function handleRotateToken() {
    if (!confirm("更换新访问令牌后，已配对的手机和手表需要使用新令牌重新连接。确认更换吗？")) {
      return;
    }
    const res = await apiPost("/local/api/token/rotate");
    showToast(res.message || "已更换新令牌");
    await refreshStatus(false);
  }

  async function handleTestRemote() {
    const url = state?.remote?.effectivePublicUrl;
    if (!url) return;
    const msgEl = $("remoteProbeMsg");
    const btn = $("testRemoteBtn");
    btn.disabled = true;
    btn.textContent = "测速中";
    msgEl.className = "remote-probe-msg";
    msgEl.textContent = "正在从本机测试外网地址…";
    msgEl.classList.remove("hidden");
    const res = await apiPost("/local/api/test-remote", { url });
    btn.disabled = false;
    btn.textContent = "测速";
    msgEl.className = `remote-probe-msg ${res.ok ? "ok" : "err"}`;
    msgEl.textContent = res.message || (res.ok ? "连通正常" : "暂未连通");
  }

  async function handleSaveCustomUrl() {
    const val = $("customUrlInput").value.trim();
    const res = await apiPost("/local/api/public-url", { url: val });
    showToast(res.message || "已保存");
    await refreshStatus(false);
  }

  async function handleClearCustomUrl() {
    $("customUrlInput").value = "";
    const res = await apiPost("/local/api/public-url", { url: "" });
    showToast(res.message || "已清除");
    await refreshStatus(false);
  }

  async function checkUpdates(force = false) {
    const btn = $("checkUpdateBtn");
    const label = $("updateBtnLabel");
    if (force) {
      btn.disabled = true;
      label.textContent = "检查中…";
    }
    try {
      const res = await apiGet(`/local/api/check-update${force ? "?force=1" : ""}`);
      const dot = $("updateDot");
      const banner = $("updateBanner");
      if (res.hasUpdate) {
        dot.classList.remove("hidden");
        label.textContent = `有新版本 v${res.latestVersion}`;
        if (!updateDismissed || force) {
          $("updateBannerTitle").textContent = `发现 GravityRemote 新版本 v${res.latestVersion}（当前 v${res.currentVersion}）`;
          $("updateBannerNotes").textContent = res.releaseNotes || "前往 GitHub Releases 页面查看本次更新内容并下载最新版。";
          $("updateDownloadLink").href = res.releaseUrl || "#";
          banner.classList.remove("hidden");
        }
        if (force) showToast(`发现新版本 v${res.latestVersion}`);
      } else {
        dot.classList.add("hidden");
        label.textContent = "检查更新";
        banner.classList.add("hidden");
        if (force) showToast(res.message || "当前已是最新版本");
      }
    } catch {
      if (force) showToast("检查更新失败，请检查网络后重试");
    } finally {
      btn.disabled = false;
      if (label.textContent === "检查中…") label.textContent = "检查更新";
    }
  }

  function bindEvents() {
    $("themeToggleBtn").addEventListener("click", () => {
      const cur = document.documentElement.getAttribute("data-theme") || "dark";
      const next = cur === "dark" ? "light" : "dark";
      localStorage.setItem("gr_theme", next);
      applyTheme(next);
    });

    $("refreshBtn").addEventListener("click", () => refreshStatus(true));
    $("checkUpdateBtn").addEventListener("click", () => checkUpdates(true));
    $("dismissUpdateBtn").addEventListener("click", () => {
      updateDismissed = true;
      $("updateBanner").classList.add("hidden");
    });

    $("openAgBtn").addEventListener("click", handleOpenAntigravity);
    $("launchAgentBtn").addEventListener("click", handleToggleLaunchAgent);

    $("copyPairingBtn").addEventListener("click", () => {
      copyText(state?.lan?.pairingCode || "", "已复制一键配对码，打开手机粘贴即可完成配置");
    });
    $("copyLanBtn").addEventListener("click", () => {
      copyText(state?.lan?.url || "", "已复制局域网地址");
    });
    $("toggleTokenBtn").addEventListener("click", () => {
      tokenVisible = !tokenVisible;
      $("tokenVal").textContent = maskToken(state?.lan?.token || "");
      $("toggleTokenBtn").textContent = tokenVisible ? "隐藏" : "显示";
    });
    $("copyTokenBtn").addEventListener("click", () => {
      copyText(state?.lan?.token || "", "已复制访问令牌");
    });
    $("rotateTokenBtn").addEventListener("click", handleRotateToken);

    $("copyRemoteBtn").addEventListener("click", () => {
      copyText(state?.remote?.effectivePublicUrl || "", "已复制外网加密地址");
    });
    $("testRemoteBtn").addEventListener("click", handleTestRemote);
    $("saveCustomUrlBtn").addEventListener("click", handleSaveCustomUrl);
    $("clearCustomUrlBtn").addEventListener("click", handleClearCustomUrl);
  }

  initTheme();
  bindEvents();
  refreshStatus(false);
  checkUpdates(false);
  pollTimer = setInterval(() => {
    if (!document.hidden) refreshStatus(false);
  }, 5000);
})();
