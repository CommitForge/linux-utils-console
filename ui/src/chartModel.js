// Pure chart-data model shared by the Overview panel.
// Neutral public names only: no host identities, paths, hardware or model names.
// Principles: real timestamps drive x positions; invalid/non-finite/missing
// readings cause visual breaks (never filtered away and bridged); no fabricated
// zero; summaries are opt-in and computed only from actual measurements.

export const DEFAULT_MAX_POINTS = 240;
export const DEFAULT_SUMMARY_WINDOW_MS = 60000;
export const CHART_WIDTH = 640;
export const CHART_HEIGHT = 160;
export const CHART_INSET = 10;

export const UNIT_LABELS = {
  PERCENT: '%', BYTES: 'B', BYTES_PER_SECOND: 'B/s', CELSIUS: '°C',
  RPM: 'rpm', TOKENS: 'tokens', TOKENS_PER_SECOND: 'tokens/s',
  MILLISECONDS: 'ms', FRAMES_PER_SECOND: 'FPS', WATTS: 'W',
  WATT_HOURS: 'Wh', COUNT: '', OPERATIONS_PER_SECOND: '/s', LOAD: 'load',
};

const STATES = new Set(['AVAILABLE', 'STALE', 'UNAVAILABLE', 'ERROR']);
const SCOPES = new Set(['HOST', 'CONTAINER', 'PROCESS', 'UNKNOWN']);
const MODES = ['system', 'ai', 'gaming'];
const AI_FIELDS = ['model', 'configuredContext', 'loadedContext', 'occupiedContext',
  'inputTokensPerSecond', 'outputTokensPerSecond'];

/** Stable sort by real timestamp; equal timestamps keep supplied order. */
export function byObservedAt(a, b) {
  return Date.parse(a.observedAt) - Date.parse(b.observedAt);
}

/** True only for finite readings with a parseable timestamp. */
export function isUsableReading(reading) {
  return !!reading && reading.state === 'AVAILABLE' && Number.isFinite(reading.value)
    && Number.isFinite(Date.parse(reading.observedAt));
}

/**
 * Cap to maxPoints, keeping the newest readings. A stable sort preserves the
 * supplied order among equal timestamps. Returns a new array, never mutates.
 */
export function capPoints(history, maxPoints = DEFAULT_MAX_POINTS) {
  if (!Array.isArray(history)) return [];
  const limit = Math.max(1, Math.trunc(maxPoints));
  if (history.length <= limit) return [...history].sort(byObservedAt);
  return [...history].sort(byObservedAt).slice(-limit);
}


/**
 * Convert observations into chart points with real-time x positions. Invalid,
 * non-finite or missing readings stay present as y:null so the renderer can
 * draw a visual break instead of silently bridging the gap. Order is stable.
 */
export function toChartPoints(history) {
  if (!Array.isArray(history)) return [];
  return [...history]
    .sort((a, b) => byObservedAt(a, b))
    .map(reading => ({
      x: Date.parse(reading?.observedAt),
      y: isUsableReading(reading) ? reading.value : null,
      reading: reading || null,
    }));
}

/** First/last usable timestamp of an ordered point list, or null when empty. */
export function timeRange(points) {
  if (!Array.isArray(points) || points.length === 0) return null;
  const first = points[0]?.x;
  const last = points[points.length - 1]?.x;
  if (!Number.isFinite(first) || !Number.isFinite(last)) return null;
  return { start: first, end: last };
}

/**
 * Map chart points into SVG viewBox coordinates. Every point keeps its real
 * timestamp x position; null/non-finite y values remain null so gaps survive.
 * Constant timestamps and constant values are guarded (never divide by zero).
 */
export function scaleChart(points, width, height, inset = 8) {
  if (!Array.isArray(points) || points.length === 0) return [];
  const finiteX = points.map(p => p.x).filter(Number.isFinite);
  const finiteY = points.map(p => p.y).filter(Number.isFinite);
  if (finiteX.length === 0) return [];
  const xMin = Math.min(...finiteX);
  const xMax = Math.max(...finiteX);
  const yMin = finiteY.length ? Math.min(...finiteY) : 0;
  const yMax = finiteY.length ? Math.max(...finiteY) : 1;
  const spanX = xMax - xMin;
  const spanY = yMax - yMin;
  const innerW = Math.max(1, width - 2 * inset);
  const innerH = Math.max(1, height - 2 * inset);
  return points.map(p => {
    const hasY = Number.isFinite(p.y);
    const x = spanX === 0 ? inset + innerW / 2
      : inset + ((p.x - xMin) / spanX) * innerW;
    // Constant values render on the mid-line rather than collapsing to zero.
    const y = !hasY ? null
      : spanY === 0 ? inset + innerH / 2
      : height - inset - ((p.y - yMin) / spanY) * innerH;
    return { x, y };
  });
}

/**
 * Split scaled chart points into contiguous polyline fragments. A fragment
 * break occurs wherever a point has no finite y: invalid/non-finite/missing
 * readings cause visual breaks and are never filtered away and connected.
 */
export function polylineSegments(scaledPoints) {
  if (!Array.isArray(scaledPoints)) return [];
  const segments = [];
  let current = [];
  for (const p of scaledPoints) {
    if (Number.isFinite(p.x) && Number.isFinite(p.y)) {
      current.push(p);
    } else if (current.length > 0) {
      segments.push(current);
      current = [];
    }
  }
  if (current.length > 0) segments.push(current);
  return segments;
}

/**
 * Opt-in window summary over actual measurements only. Returns null when no
 * usable reading falls inside the window — never fabricates a zero or count.
 * Mean/count describe the supplied samples; callers must not present sums of
 * gauge percentages/temperatures as meaningful totals.
 */
export function windowSummary(readings, windowMs = DEFAULT_SUMMARY_WINDOW_MS, now = Date.now()) {
  if (!Array.isArray(readings) || readings.length === 0) return null;
  if (!Number.isFinite(windowMs) || windowMs <= 0 || !Number.isFinite(now)) return null;
  const cutoff = now - windowMs;
  const usable = readings.filter(r =>
    isUsableReading(r) && Date.parse(r.observedAt) >= cutoff && Date.parse(r.observedAt) <= now
  );
  if (usable.length === 0) return null;
  let min = Infinity, max = -Infinity, sum = 0;
  for (const r of usable) {
    if (r.value < min) min = r.value;
    if (r.value > max) max = r.value;
    sum += r.value;
  }
  return { min, max, mean: sum / usable.length, count: usable.length };
}

/**
 * Even time axis ticks from real timestamps, plus y bounds for scaling.
 * Empty input yields empty ticks and a neutral y range (no fabricated data).
 */
export function timeAxis(points, maxTicks = 5) {
  const finite = points.filter(p => Number.isFinite(p.x));
  if (finite.length === 0) return { ticks: [], yMin: null, yMax: null };
  const xs = finite.map(p => p.x);
  const xMin = Math.min(...xs);
  const xMax = Math.max(...xs);
  const count = Math.max(1, Math.min(maxTicks, finite.length));
  const ticks = [];
  for (let i = 0; i < count; i++) {
    const t = count === 1 ? xMin : xMin + ((xMax - xMin) * i) / (count - 1);
    ticks.push(t);
  }
  const ys = finite.map(p => p.y).filter(Number.isFinite);
  return {
    ticks,
    yMin: ys.length ? Math.min(...ys) : null,
    yMax: ys.length ? Math.max(...ys) : null,
  };
}




/** Normalize a metric row from the snapshot contract; keep honest states. */
function normalizeMetric(metric) {
  if (!metric || typeof metric !== 'object') return null;
  const state = STATES.has(metric.state) ? metric.state : 'UNAVAILABLE';
  const scope = SCOPES.has(metric.scope) ? metric.scope : 'UNKNOWN';
  const value = ['AVAILABLE', 'STALE'].includes(state) && Number.isFinite(metric.value) ? metric.value : null;
  const history = Array.isArray(metric.history)
    ? metric.history.slice(-DEFAULT_MAX_POINTS).map(h => h && STATES.has(h.state) ? h : {...h, value:null, state:'UNAVAILABLE'})
    : [];
  return { id: String(metric.id ?? ''), label: String(metric.label ?? ''),
    unit: String(metric.unit ?? ''), value, state, scope,
    observedAt: metric.observedAt ?? null, history, source: typeof metric.source === 'string' ? metric.source : null,
    reason: typeof metric.reason === 'string' ? metric.reason : null };
}

/** AI facts stay separate: configured vs loaded vs occupied are never conflated. */
function normalizeAi(ai) {
  const out = {};
  for (const f of AI_FIELDS) out[f] = null;
  if (!ai || typeof ai !== 'object') return out;
  if (typeof ai.model === 'string' && ai.model.trim()) out.model = ai.model.trim();
  for (const f of ['configuredContext', 'loadedContext', 'occupiedContext',
    'inputTokensPerSecond', 'outputTokensPerSecond','inputTokens','outputTokens','generationMillis','promptMillis']) {
    if (Number.isFinite(ai[f]) && ai[f] >= 0) out[f] = ai[f];
  }
  for (const f of ['runtime','version','cacheType','state','reason','source','observedAt','throughputObservedAt','requestObservedAt','occupiedContextObservedAt','residency','quantization'])
    if (typeof ai[f] === 'string') out[f] = ai[f];
  for (const f of ['modelBytes','vramBytes','ramLimitBytes','cpuLimit']) if (Number.isFinite(ai[f]) && ai[f] >= 0) out[f] = ai[f];
  if (typeof ai.flashAttention === 'boolean') out.flashAttention = ai.flashAttention;
  if (typeof ai.running === 'boolean') out.running = ai.running;
  out.models = Array.isArray(ai.models) ? ai.models.slice(0,32).filter(m=>typeof m?.model==='string').map(m=>({model:m.model,sizeBytes:Number.isFinite(m.sizeBytes)&&m.sizeBytes>=0?m.sizeBytes:null})) : [];
  out.memoryLimits = ai.memoryLimits && ['targetGiB','stopGiB','criticalGiB'].every(key=>Number.isFinite(ai.memoryLimits[key])&&ai.memoryLimits[key]>0) ? ai.memoryLimits : null;
  return out;
}

/**
 * Normalize a raw snapshot into the shape the panel renders. Absent AI model,
 * context or throughput remain null; no values are invented and missing sources
 * stay honestly empty.
 */
export function normalizeSnapshot(snapshot) {
  const src = snapshot && typeof snapshot === 'object' ? snapshot : {};
  const status = ['loading', 'ready', 'error'].includes(src.status) ? src.status : 'loading';
  const metrics = Array.isArray(src.metrics) ? src.metrics.map(normalizeMetric).filter(Boolean) : [];
  const ai = normalizeAi(src.ai);
  const scope = SCOPES.has(src.scope) ? src.scope : 'UNKNOWN';
  const updatedAt = typeof src.updatedAt === 'string' && Number.isFinite(Date.parse(src.updatedAt))
    ? src.updatedAt : null;
  return { status, updatedAt, scope, metrics, ai };
}

/**
 * Select which supplied metrics a monitoring mode shows. The mode selector
 * never changes lifecycle or settings; it only picks a subset of real data.
 * The caller (App/API adapter) decides which metric ids belong to each mode;
 * an empty selection is an honest empty state, not an error.
 */
export function metricsForMode(metrics, modeMetricIds) {
  const list = Array.isArray(metrics) ? metrics : [];
  if (!Array.isArray(modeMetricIds)) return list;
  const allowed = new Set(modeMetricIds);
  return list.filter(m => allowed.has(m.id));
}

/** Mode selector labels; the selector only switches the monitoring view. */
export const MODE_LABELS = { system: 'System', ai: 'AI', gaming: 'Gaming' };
export { MODES };

/**
 * Build the view model for one metric: chart points, axes, optional summary.
 * Summary is opt-in (when summary is provided); gaps are preserved as null y.
 */
export function metricViewModel(metric, options = {}) {
  const { maxPoints = DEFAULT_MAX_POINTS, summaryWindowMs = null, now = Date.now() } = options;
  const capped = capPoints(metric.history, maxPoints);
  const points = toChartPoints(capped);
  const scaled = scaleChart(points, CHART_WIDTH, CHART_HEIGHT, CHART_INSET);
  const segments = polylineSegments(scaled);
  const axis = timeAxis(points);
  const summary = summaryWindowMs
    ? windowSummary(capped, summaryWindowMs, now)
    : null;
  return { metric, points, scaled, segments, axis, summary, capped };
}

/** Shared hardware readings stay visible in AI and gaming views. */
export function selectModeMetrics(metrics, mode) {
  const shared = /^(runtime|system|host|cpu|memory|swap|gpu|sensor|network|net|disk|storage|filesystem)[.-]/;
  return metrics.filter(m => mode === 'system' || shared.test(m.id)
    || (mode === 'ai' ? /^(ai|ollama|inference)[.-]/.test(m.id) || ['TOKENS','TOKENS_PER_SECOND'].includes(m.unit)
      : ['FRAMES_PER_SECOND'].includes(m.unit) || /^(gaming|game|render)[.-]/.test(m.id)));
}

export function formatMetricValue(value, unit) {
  if (!Number.isFinite(value) || !(unit in UNIT_LABELS)) return '—';
  if (unit === 'BYTES' || unit === 'BYTES_PER_SECOND') {
    const labels = ['B','KiB','MiB','GiB','TiB'];
    const index = value === 0 ? 0 : Math.min(4, Math.max(0, Math.floor(Math.log(Math.abs(value))/Math.log(1024))));
    return `${(value/1024**index).toLocaleString(undefined,{maximumFractionDigits:1})} ${labels[index]}${unit==='BYTES_PER_SECOND'?'/s':''}`;
  }
  const suffix=UNIT_LABELS[unit];
  return `${value.toLocaleString(undefined,{maximumFractionDigits:2})}${suffix && !['PERCENT','CELSIUS'].includes(unit)?' ':''}${suffix}`;
}

/** The overview groups collectors without hard-coding hardware or device names. */
export const METRIC_GROUPS = {
  compute: {title:'Compute & memory', icon:'◉'}, gpu: {title:'Graphics & thermals', icon:'▧'},
  storage: {title:'Storage', icon:'▤'}, network: {title:'Network', icon:'⇅'},
  ai: {title:'Inference', icon:'✦'}, gaming: {title:'Gaming', icon:'◈'}, other:{title:'Other measurements',icon:'⌁'},
};
export function metricGroup(metric) {
  const id = metric.id.toLowerCase();
  if (/^(ai|ollama|inference)[.-]/.test(id) || ['TOKENS','TOKENS_PER_SECOND'].includes(metric.unit)) return 'ai';
  if (/^(gpu|sensor)[.-]/.test(id) || ['CELSIUS','RPM','WATTS'].includes(metric.unit)) return 'gpu';
  if (/^(network|net)[.-]/.test(id) || /[.-](network|net)[.-]/.test(id)) return 'network';
  if (/^(disk|storage|filesystem)[.-]/.test(id) || /[.-](disk|storage|filesystem)[.-]/.test(id)) return 'storage';
  if (/^(gaming|game|render)[.-]/.test(id) || metric.unit === 'FRAMES_PER_SECOND') return 'gaming';
  if (/^(runtime|system|host|cpu|memory|swap)[.-]/.test(id)) return 'compute';
  return 'other';
}

export function isTransferCounter(metric) {
  return metric.unit === 'BYTES' && /^(network|disk)[.-].*\.total$/.test(metric.id);
}
/** Sum only measured increments of one monotonic OS byte counter. Reset,
 * missing and long-gap intervals remain unknown and are never joined. */
export function cumulativeCounter(metric, maxGapMs = 15000) {
  if (!isTransferCounter(metric) || !Number.isFinite(maxGapMs) || maxGapMs <= 0) return null;
  let previous = null, total = 0, coveredMs = 0, intervals = 0;
  const history = capPoints(metric.history).map(sample => {
    const valid = isUsableReading(sample) && sample.value >= 0;
    const elapsed = previous ? Date.parse(sample.observedAt)-Date.parse(previous.observedAt) : 0;
    const connected = valid && previous && elapsed > 0 && elapsed <= maxGapMs && sample.value >= previous.value;
    if (connected) { total += sample.value-previous.value; coveredMs += elapsed; intervals++; }
    previous = valid ? sample : null;
    return {...sample, value:connected?total:null, state:connected?'AVAILABLE':'UNAVAILABLE'};
  });
  return {history, total:intervals?total:null, coveredMs, intervals};
}

export function metricDevice(metric) {
  const parts=metric.id.split('.');
  return /^(gpu|sensor|network|disk|filesystem)$/.test(parts[0]) && parts.length>2 ? parts.slice(0,2).join('.') : null;
}

/** Keep stable device ids while displaying the detected hardware name. */
export function metricDeviceLabel(metrics,device) {
  const prefix=metrics.find(m=>metricDevice(m)===device&&m.id.endsWith('.load'));
  if(prefix?.label?.includes(' · '))return prefix.label.replace(/ GPU busy$/, '');
  return device;
}
