const state = {
  presets: [],
  activePresetId: null,
  selectedFile: null,
  currentResult: null,
  activeTab: "findings",
};

const el = {
  motionToggle: document.getElementById("motionToggle"),
  runtimeMeta: document.getElementById("runtimeMeta"),
  dropzone: document.getElementById("dropzone"),
  fileInput: document.getElementById("fileInput"),
  fileNameDisplay: document.getElementById("fileNameDisplay"),
  presetButtons: document.getElementById("presetButtons"),
  dumpInput: document.getElementById("dumpInput"),
  lineCount: document.getElementById("lineCount"),
  analyzeBtn: document.getElementById("analyzeBtn"),
  clearBtn: document.getElementById("clearBtn"),
  statusMsg: document.getElementById("statusMsg"),
  sourceSubtitle: document.getElementById("sourceSubtitle"),
  copyMdBtn: document.getElementById("copyMdBtn"),
  downloadMdBtn: document.getElementById("downloadMdBtn"),
  downloadJsonBtn: document.getElementById("downloadJsonBtn"),
  kpiScore: document.getElementById("kpiScore"),
  kpiVerdict: document.getElementById("kpiVerdict"),
  kpiThreads: document.getElementById("kpiThreads"),
  kpiDeadlocks: document.getElementById("kpiDeadlocks"),
  kpiBlocked: document.getElementById("kpiBlocked"),
  stateLegend: document.getElementById("stateLegend"),
  stateTrack: document.getElementById("stateTrack"),
  tabContent: document.getElementById("tabContent"),
  tabs: Array.from(document.querySelectorAll(".tab-btn")),
};

function escapeHtml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function updateLineCount() {
  const val = el.dumpInput.value;
  const lines = val ? val.split(/\r?\n/).length : 0;
  el.lineCount.textContent = `${lines} lines`;
}

function setStatus(msg, isError = false) {
  el.statusMsg.textContent = msg;
  el.statusMsg.classList.toggle("error", isError);
}

async function init() {
  bindEvents();
  try {
    const [healthRes, presetsRes] = await Promise.all([
      fetch("/api/health"),
      fetch("/api/presets"),
    ]);
    if (healthRes.ok) {
      const h = await healthRes.json();
      el.runtimeMeta.textContent = `Java ${h.javaVersion || "17"} HTTP Engine`;
    }
    if (presetsRes.ok) {
      const p = await presetsRes.json();
      state.presets = p.presets || [];
      renderPresets();
      if (state.presets.length > 0) {
        selectPreset(state.presets[0].id, true);
      }
    }
  } catch (err) {
    setStatus("Unable to reach analysis engine.", true);
  }
}

function bindEvents() {
  el.motionToggle.addEventListener("click", () => {
    const reduced = document.body.classList.toggle("reduced-motion");
    el.motionToggle.textContent = reduced ? "Motion: Reduced" : "Motion: On";
    el.motionToggle.setAttribute("aria-pressed", String(reduced));
  });

  el.dumpInput.addEventListener("input", () => {
    state.selectedFile = null;
    el.fileNameDisplay.textContent = "Using pasted dump text";
    updateLineCount();
  });

  el.clearBtn.addEventListener("click", () => {
    state.selectedFile = null;
    state.activePresetId = null;
    el.fileInput.value = "";
    el.dumpInput.value = "";
    el.fileNameDisplay.textContent = "No file selected";
    renderPresets();
    updateLineCount();
    setStatus("");
  });

  el.fileInput.addEventListener("change", (ev) => {
    const file = ev.target.files?.[0];
    if (file) handleFileSelection(file);
  });

  ["dragenter", "dragover"].forEach((evt) => {
    el.dropzone.addEventListener(evt, (e) => {
      e.preventDefault();
      el.dropzone.classList.add("dragover");
    });
  });

  ["dragleave", "drop"].forEach((evt) => {
    el.dropzone.addEventListener(evt, (e) => {
      e.preventDefault();
      el.dropzone.classList.remove("dragover");
    });
  });

  el.dropzone.addEventListener("drop", (e) => {
    const file = e.dataTransfer?.files?.[0];
    if (file) handleFileSelection(file);
  });

  el.analyzeBtn.addEventListener("click", () => runAnalysis());

  el.tabs.forEach((btn) => {
    btn.addEventListener("click", () => {
      state.activeTab = btn.dataset.tab;
      el.tabs.forEach((b) => {
        const active = b.dataset.tab === state.activeTab;
        b.classList.toggle("active", active);
        b.setAttribute("aria-selected", String(active));
      });
      renderActiveTab();
    });
  });

  el.copyMdBtn.addEventListener("click", async () => {
    if (!state.currentResult) return;
    await navigator.clipboard.writeText(state.currentResult.markdownReport || "");
    setStatus("Copied Markdown RCA to clipboard.");
  });

  el.downloadMdBtn.addEventListener("click", () => {
    if (!state.currentResult) return;
    const base = (state.currentResult.sourceName || "thread-dump").replace(/\.[^.]+$/, "");
    downloadBlob(state.currentResult.markdownReport || "", `${base}-rca.md`, "text/markdown;charset=utf-8");
  });

  el.downloadJsonBtn.addEventListener("click", () => {
    if (!state.currentResult) return;
    const base = (state.currentResult.sourceName || "thread-dump").replace(/\.[^.]+$/, "");
    downloadBlob(JSON.stringify(state.currentResult, null, 2), `${base}-telemetry.json`, "application/json;charset=utf-8");
  });
}

function handleFileSelection(file) {
  state.selectedFile = file;
  state.activePresetId = null;
  renderPresets();
  el.fileNameDisplay.textContent = `${file.name} (${(file.size / 1024).toFixed(1)} KB)`;
  const reader = new FileReader();
  reader.onload = () => {
    el.dumpInput.value = String(reader.result || "");
    updateLineCount();
    runAnalysis(true);
  };
  reader.readAsText(file);
}

function renderPresets() {
  el.presetButtons.innerHTML = state.presets
    .map(
      (p) =>
        `<button class="preset-btn ${state.activePresetId === p.id ? "active" : ""}" data-preset="${escapeHtml(p.id)}" type="button">${escapeHtml(p.name || p.id)}</button>`
    )
    .join("");

  el.presetButtons.querySelectorAll(".preset-btn").forEach((btn) => {
    btn.addEventListener("click", () => selectPreset(btn.dataset.preset, true));
  });
}

function selectPreset(presetId, autoAnalyze = false) {
  const preset = state.presets.find((p) => p.id === presetId);
  if (!preset) return;
  state.activePresetId = preset.id;
  state.selectedFile = null;
  el.dumpInput.value = preset.dump;
  el.fileNameDisplay.textContent = `Preset: ${preset.name || preset.id}`;
  renderPresets();
  updateLineCount();
  if (autoAnalyze) runAnalysis(false, `${preset.id}.tdump`);
}

async function runAnalysis(useMultipart = false, overrideSource = null) {
  el.analyzeBtn.disabled = true;
  setStatus("Running wait-for graph and contention analysis...");
  try {
    let response;
    if (useMultipart && state.selectedFile) {
      const form = new FormData();
      form.append("file", state.selectedFile, state.selectedFile.name);
      response = await fetch("/api/analyze", { method: "POST", body: form });
    } else {
      const dump = el.dumpInput.value;
      const sourceName = overrideSource || state.selectedFile?.name || "pasted-thread-dump.txt";
      response = await fetch("/api/analyze", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ dump, sourceName }),
      });
    }

    const data = await response.json();
    if (!response.ok) {
      throw new Error(data.error || "Analysis failed.");
    }
    state.currentResult = data;
    renderResult(data);
    setStatus(`Analyzed ${data.totalThreads} threads.`);
  } catch (err) {
    setStatus(err.message || "Failed to analyze dump.", true);
  } finally {
    el.analyzeBtn.disabled = false;
  }
}

function renderResult(res) {
  el.sourceSubtitle.textContent = `Source: ${res.sourceName} (${res.totalThreads} threads, ${res.daemonThreads} daemon)`;
  el.copyMdBtn.disabled = false;
  el.downloadMdBtn.disabled = false;
  el.downloadJsonBtn.disabled = false;

  el.kpiScore.textContent = `${res.healthScore}/100`;
  el.kpiVerdict.textContent = res.verdict.replace(/_/g, " ");
  el.kpiVerdict.className = `kpi-value kpi-verdict ${
    res.verdict === "HEALTHY"
      ? "verdict-healthy"
      : res.verdict === "CRITICAL_INCIDENT"
      ? "verdict-critical"
      : "verdict-degraded"
  }`;
  el.kpiThreads.textContent = String(res.totalThreads);
  el.kpiDeadlocks.textContent = String(res.deadlockCount);
  el.kpiBlocked.textContent = String(res.stateCounts?.BLOCKED ?? 0);

  renderStateDistribution(res.stateCounts || {}, res.totalThreads || 1);
  renderActiveTab();
}

function renderStateDistribution(counts, total) {
  const segments = [
    { key: "RUNNABLE", label: "RUNNABLE", cls: "seg-runnable", color: "#2346FF" },
    { key: "BLOCKED", label: "BLOCKED", cls: "seg-blocked", color: "#DC2626" },
    { key: "WAITING", label: "WAITING", cls: "seg-waiting", color: "#D97706" },
    { key: "TIMED_WAITING", label: "TIMED_WAITING", cls: "seg-timed", color: "#64748B" },
  ];

  el.stateLegend.innerHTML = segments
    .map(
      (s) =>
        `<span class="legend-item"><span class="legend-dot" style="background:${s.color}"></span>${s.label}: ${counts[s.key] || 0}</span>`
    )
    .join("");

  el.stateTrack.innerHTML = segments
    .map((s) => {
      const pct = ((counts[s.key] || 0) / Math.max(1, total)) * 100;
      return pct > 0 ? `<div class="state-seg ${s.cls}" style="width:${pct.toFixed(2)}%"></div>` : "";
    })
    .join("");
}

function renderActiveTab() {
  const res = state.currentResult;
  if (!res) return;

  if (state.activeTab === "findings") {
    const findings = res.findings || [];
    if (findings.length === 0) {
      el.tabContent.innerHTML = `<div class="empty-state"><p>No deadlocks, lock-contention storms, or pool exhaustion detected. All thread pools are operating within healthy bounds.</p></div>`;
      return;
    }
    el.tabContent.innerHTML = `<div class="finding-list">${findings
      .map(
        (f) => `
      <article class="finding-card sev-${escapeHtml(f.severity)}">
        <div class="finding-head">
          <span class="finding-title">${escapeHtml(f.title)}</span>
          <span class="finding-sev">${escapeHtml(f.severity)} / ${escapeHtml(f.id)}</span>
        </div>
        <p class="finding-detail">${escapeHtml(f.detail)}</p>
        <p class="finding-fix"><strong>Remediation:</strong> ${escapeHtml(f.remediation)}</p>
      </article>`
      )
      .join("")}</div>`;
    return;
  }

  if (state.activeTab === "locks") {
    const locks = res.lockHotspots || [];
    if (locks.length === 0) {
      el.tabContent.innerHTML = `<div class="empty-state"><p>No contended monitor locks found in this thread dump.</p></div>`;
      return;
    }
    el.tabContent.innerHTML = `
      <div class="data-table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>Lock Address</th>
              <th>Monitor Class</th>
              <th>Owner Thread</th>
              <th>Waiters</th>
              <th>Blocked</th>
            </tr>
          </thead>
          <tbody>
            ${locks
              .map(
                (l) => `
              <tr>
                <td class="mono">&lt;${escapeHtml(l.address)}&gt;</td>
                <td class="mono">${escapeHtml(l.lockClass)}</td>
                <td><strong>${escapeHtml(l.ownerThread)}</strong><div class="mono-muted">${escapeHtml(l.ownerState)}</div></td>
                <td class="mono">${escapeHtml(l.waiterCount)}</td>
                <td class="mono">${escapeHtml(l.blockedCount)}</td>
              </tr>`
              )
              .join("")}
          </tbody>
        </table>
      </div>`;
    return;
  }

  if (state.activeTab === "pools") {
    const pools = res.pools || [];
    el.tabContent.innerHTML = `
      <div class="data-table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>Thread Pool</th>
              <th>Total</th>
              <th>Runnable</th>
              <th>Blocked</th>
              <th>Waiting</th>
              <th>Timed Wait</th>
              <th>Busy %</th>
            </tr>
          </thead>
          <tbody>
            ${pools
              .map(
                (p) => `
              <tr>
                <td class="mono"><strong>${escapeHtml(p.poolName)}</strong></td>
                <td class="mono">${escapeHtml(p.total)}</td>
                <td class="mono">${escapeHtml(p.runnable)}</td>
                <td class="mono">${escapeHtml(p.blocked)}</td>
                <td class="mono">${escapeHtml(p.waiting)}</td>
                <td class="mono">${escapeHtml(p.timedWaiting)}</td>
                <td class="mono">${escapeHtml(p.busyPct)}%</td>
              </tr>`
              )
              .join("")}
          </tbody>
        </table>
      </div>`;
    return;
  }

  if (state.activeTab === "clusters") {
    const clusters = res.stackClusters || [];
    el.tabContent.innerHTML = clusters
      .map(
        (c) => `
      <article class="cluster-card">
        <div class="cluster-head">
          <span class="mono"><strong>${escapeHtml(c.count)} thread(s)</strong> in ${escapeHtml(c.state)}</span>
          <span class="mono-muted">${escapeHtml((c.sampleThreads || []).join(", "))}</span>
        </div>
        <pre class="cluster-frames">${escapeHtml((c.frames || []).join("\n") || "(no stack frames)")}</pre>
      </article>`
      )
      .join("");
    return;
  }

  if (state.activeTab === "markdown") {
    el.tabContent.innerHTML = `<pre class="md-preview">${escapeHtml(res.markdownReport || "")}</pre>`;
  }
}

function downloadBlob(content, filename, mime) {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

init();
