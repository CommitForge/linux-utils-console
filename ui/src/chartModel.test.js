import {metricGroup,cumulativeCounter} from './chartModel.js';
// Pure-function tests for the chart data model. Run: node src/chartModel.test.js
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_MAX_POINTS, DEFAULT_SUMMARY_WINDOW_MS, UNIT_LABELS, MODE_LABELS,
  byObservedAt, isUsableReading, capPoints, toChartPoints, timeRange,
  scaleChart, polylineSegments, windowSummary, timeAxis,
  normalizeSnapshot, metricsForMode, metricViewModel, selectModeMetrics, formatMetricValue,
} from './chartModel.js';

const at = (t, value, state = 'AVAILABLE') => ({
  observedAt: new Date(t).toISOString(), value, state,
  id: 'test.metric', label: 'Test', unit: 'PERCENT', scope: 'HOST',
});
const T0 = Date.parse('2026-01-01T00:00:00Z');

test('byObservedAt sorts by real timestamp and is stable for duplicates', () => {
  const a = at(T0 + 1000, 1), b = at(T0, 2), c = at(T0 + 1000, 3);
  const sorted = [a, b, c].sort(byObservedAt);
  assert.deepEqual(sorted.map(r => r.value), [2, 1, 3]); // duplicate order kept
});

test('isUsableReading rejects non-finite values and bad timestamps', () => {
  assert.equal(isUsableReading(at(T0, 5)), true);
  assert.equal(isUsableReading(at(T0, NaN)), false);
  assert.equal(isUsableReading(at(T0, Infinity)), false);
  assert.equal(isUsableReading(at(T0, null)), false);
  assert.equal(isUsableReading({ ...at(T0, 1), observedAt: 'not-a-date' }), false);
  assert.equal(isUsableReading(null), false);
});

test('capPoints keeps newest points and never mutates the input', () => {
  const history = Array.from({ length: 300 }, (_, i) => at(T0 + i * 1000, i));
  const frozen = Object.freeze(history);
  const capped = capPoints(frozen, 100);
  assert.equal(capped.length, 100);
  assert.equal(capped[0].value, 200); // newest retained
  assert.equal(capped[99].value, 299);
  assert.equal(history.length, 300); // input untouched
  assert.deepEqual(capPoints(null), []);
  assert.deepEqual(capPoints([], 5), []);
});

test('toChartPoints preserves gaps: invalid readings stay as null y', () => {
  const history = [
    at(T0, 10), { ...at(T0 + 1000, NaN) }, at(T0 + 2000, 30),
    { ...at(T0 + 3000, null) }, at(T0 + 4000, 50),
  ];
  const points = toChartPoints(history);
  assert.equal(points.length, 5);
  assert.deepEqual(points.map(p => p.y), [10, null, 30, null, 50]);
  // x positions come from real timestamps, not indices
  assert.ok(points[1].x === T0 + 1000);
  assert.ok(points[3].x === T0 + 3000);
});

test('scaleChart maps real timestamps to x and guards constant value/timestamp', () => {
  const pts = [{ x: T0, y: 0 }, { x: T0 + 1000, y: 50 }, { x: T0 + 2000, y: 100 }];
  const scaled = scaleChart(pts, 200, 100, 10);
  assert.equal(scaled.length, 3);
  assert.ok(scaled[0].x < scaled[1].x && scaled[1].x < scaled[2].x);
  assert.ok(scaled[2].y < scaled[0].y); // higher value -> higher on screen
  // constant values render on a mid-line, not collapsed to zero
  const flat = scaleChart([{ x: T0, y: 7 }, { x: T0, y: 7 }], 100, 100, 10);
  assert.equal(flat[0].y, flat[1].y);
  assert.ok(flat[0].y > 10 && flat[0].y < 90);
  // null y stays null (gap survives scaling)
  const gapped = scaleChart([{ x: T0, y: null }, { x: T0 + 1, y: 5 }], 100, 100, 10);
  assert.equal(gapped[0].y, null);
  assert.deepEqual(scaleChart([], 100, 100, 10), []);
});

test('polylineSegments breaks at every invalid reading, never bridges gaps', () => {
  const pts = [
    { x: 0, y: 1 }, { x: 1, y: 2 }, { x: 2, y: NaN },
    { x: 3, y: 4 }, { x: 4, y: null }, { x: 5, y: 6 },
  ];
  const scaled = scaleChart(pts, 100, 100, 10);
  assert.equal(scaled[2].y, null); // NaN stays a gap
  assert.equal(scaled[4].y, null); // null stays a gap
  const segments = polylineSegments(scaled);
  // Each break splits: {0,1} | {3} | {5}
  assert.equal(segments.length, 3);
  assert.equal(segments[0].length, 2);
  assert.equal(segments[1].length, 1);
  assert.equal(segments[2].length, 1);
  assert.deepEqual(polylineSegments([]), []);
});

test('windowSummary is opt-in and counts only real measurements', () => {
  const now = T0 + 30000;
  const readings = [at(T0 + 5000, 10), at(T0 + 15000, 20), at(T0 + 25000, 30)];
  const s = windowSummary(readings, DEFAULT_SUMMARY_WINDOW_MS, now);
  assert.deepEqual(s, { min: 10, max: 30, mean: 20, count: 3 });
  // Window boundary is inclusive: cutoff = now - windowMs, so readings at
  // exactly the cutoff are counted (>=), matching the filter semantics.
  const boundary = windowSummary(readings, 15000, now); // cutoff = T0+15000
  assert.equal(boundary.count, 2); // T0+15000 included (boundary), T0+5000 excluded
  // empty input -> null, never fabricated zero
  assert.equal(windowSummary([], 60000, now), null);
  assert.equal(windowSummary([at(T0, NaN)], 60000, now), null);
  assert.equal(windowSummary(readings, 0, now), null); // invalid window -> null
});

test('timeAxis gives even real-time ticks; empty input stays empty', () => {
  const pts = [0, 1, 2, 3, 4].map(i => ({ x: T0 + i * 1000, y: i }));
  const axis = timeAxis(pts, 5);
  assert.equal(axis.ticks.length, 5);
  assert.equal(axis.ticks[0], T0);
  assert.equal(axis.ticks[4], T0 + 4000);
  const empty = timeAxis([], 5);
  assert.deepEqual(empty.ticks, []);
  assert.equal(empty.yMin, null);
});

test('normalizeSnapshot keeps honest states and nulls for absent AI facts', () => {
  const snap = normalizeSnapshot({
    status: 'ready', updatedAt: '2026-01-01T00:00:20Z', scope: 'HOST',
    metrics: [{ id: 'a.b', label: 'A', unit: 'PERCENT', value: 5, state: 'AVAILABLE',
      scope: 'HOST', observedAt: '2026-01-01T00:00:19Z', history: [] }],
    ai: { model: null, configuredContext: null, loadedContext: null,
      occupiedContext: null, inputTokensPerSecond: null, outputTokensPerSecond: null },
  });
  assert.equal(snap.status, 'ready');
  assert.equal(snap.metrics.length, 1);
  assert.equal(snap.metrics[0].value, 5);
  assert.equal(snap.ai.model, null);
  assert.equal(snap.ai.occupiedContext, null);
  // garbage input degrades to loading/empty, never throws
  const bad = normalizeSnapshot(null);
  assert.equal(bad.status, 'loading');
  assert.deepEqual(bad.metrics, []);
  assert.equal(normalizeSnapshot({ status: 'weird' }).status, 'loading');
});

test('metricsForMode only filters by supplied ids; empty subset is honest', () => {
  const metrics = [{ id: 'a' }, { id: 'b' }, { id: 'c' }];
  assert.equal(metricsForMode(metrics, ['a', 'c']).length, 2);
  assert.equal(metricsForMode(metrics, []).length, 0);
  assert.equal(metricsForMode(metrics, undefined).length, 3);
  assert.equal(metricsForMode(null, ['a']).length, 0);
});

test('metricViewModel wires points, segments, axis and opt-in summary', () => {
  const metric = { id: 'x.y', label: 'X', unit: 'PERCENT', state: 'AVAILABLE',
    scope: 'HOST', observedAt: new Date(T0 + 2000).toISOString(),
    history: [at(T0, 1), at(T0 + 1000, NaN), at(T0 + 2000, 3)] };
  const noSummary = metricViewModel(metric, { summaryWindowMs: null, now: T0 + 5000 });
  assert.equal(noSummary.summary, null);
  // NaN breaks the line into two fragments
  assert.equal(noSummary.segments.length, 2);
  assert.equal(noSummary.segments[0].length, 1);
  assert.equal(noSummary.segments[1].length, 1);
  const withSummary = metricViewModel(metric, { summaryWindowMs: 60000, now: T0 + 5000 });
  assert.equal(withSummary.summary.count, 2);
  assert.equal(withSummary.summary.mean, 2);
});

test('unit labels and mode labels exist for every documented unit', () => {
  for (const u of ['PERCENT', 'BYTES', 'BYTES_PER_SECOND', 'CELSIUS', 'RPM',
    'TOKENS', 'TOKENS_PER_SECOND', 'MILLISECONDS', 'FRAMES_PER_SECOND', 'WATTS',
    'WATT_HOURS', 'COUNT', 'OPERATIONS_PER_SECOND', 'LOAD']) {
    assert.ok(u in UNIT_LABELS, `missing unit label: ${u}`);
  }
  assert.deepEqual(Object.keys(MODE_LABELS), ['system', 'ai', 'gaming']);
});


test('error and stale samples break live chart lines and do not enter summaries',()=>{
 const readings=[at(T0,1),at(T0+1000,99,'ERROR'),at(T0+2000,77,'STALE'),at(T0+3000,3)];
 assert.deepEqual(toChartPoints(readings).map(p=>p.y),[1,null,null,3]);
 assert.deepEqual(windowSummary(readings,60000,T0+4000),{min:1,max:3,mean:2,count:2});
});
test('summaries exclude future observations and move with the requested time',()=>{
 const readings=[at(T0,1),at(T0+1000,2),at(T0+99999,999)];
 assert.equal(windowSummary(readings,60000,T0+2000).mean,1.5);
 assert.equal(windowSummary(readings,60000,T0+80000),null);
});

test('AI and gaming retain the common hardware measurements',()=>{
 const metrics=[{id:'runtime.cpu.load'},{id:'runtime.memory.free'},{id:'ai.throughput',unit:'TOKENS_PER_SECOND'},{id:'game.fps',unit:'FRAMES_PER_SECOND'}];
 assert.deepEqual(selectModeMetrics(metrics,'gaming').map(m=>m.id),['runtime.cpu.load','runtime.memory.free','game.fps']);
 assert.deepEqual(selectModeMetrics(metrics,'ai').map(m=>m.id),['runtime.cpu.load','runtime.memory.free','ai.throughput']);
});
test('byte values have readable binary units and unknown values stay unavailable',()=>{
 assert.equal(formatMetricValue(2*1024**3,'BYTES'),'2 GiB');
 assert.equal(formatMetricValue(0,'BYTES'),'0 B');
 assert.equal(formatMetricValue(1024,'BYTES_PER_SECOND'),'1 KiB/s');
 assert.equal(formatMetricValue(null,'BYTES'),'—');
});


test('AI metadata retains measured throughput provenance and distinct contexts',()=>{
 const ai=normalizeSnapshot({ai:{model:'generic-model',configuredContext:131072,loadedContext:65536,
   occupiedContext:1234,inputTokensPerSecond:0,outputTokensPerSecond:39.7,inputTokens:235,outputTokens:24,
   runtime:'Inference',version:'1.0',source:'Inference endpoint',cacheType:'q4_0',flashAttention:true,
   throughputObservedAt:'2026-01-01T00:00:00Z',generationMillis:800}}).ai;
 assert.equal(ai.configuredContext,131072);assert.equal(ai.loadedContext,65536);assert.equal(ai.occupiedContext,1234);
 assert.equal(ai.inputTokensPerSecond,0);assert.equal(ai.outputTokensPerSecond,39.7);
 assert.equal(ai.cacheType,'q4_0');assert.equal(ai.flashAttention,true);assert.equal(ai.outputTokens,24);
 assert.equal(normalizeSnapshot({ai:{loadedContext:-1,outputTokensPerSecond:Infinity}}).ai.loadedContext,null);
});
test('mode views retain filesystem capacity and every shared hardware provider',()=>{
 const metrics=['filesystem.root.available','system.swap.used','disk.device.read.rate','sensor.hwmon0.temp1','network.nic.receive.rate','gpu.card0.load'].map(id=>({id}));
 assert.deepEqual(selectModeMetrics(metrics,'ai'),metrics);assert.deepEqual(selectModeMetrics(metrics,'gaming'),metrics);
});
test('metric groups separate capacity, transfers, temperatures and inference',()=>{
 for(const [id,unit,group] of [['filesystem.root.available','BYTES','storage'],['network.nic.receive.rate','BYTES_PER_SECOND','network'],['sensor.hwmon0.temp1','CELSIUS','gpu'],['system.cpu.load','PERCENT','compute'],['ai.output.speed','TOKENS_PER_SECOND','ai']])
   assert.equal(metricGroup({id,unit}),group);
});
test('cumulative transfers use counter deltas only on connected measured intervals',()=>{
 const metric={id:'network.nic.receive.total',unit:'BYTES',history:[at(T0,100),at(T0+5000,300),at(T0+10000,500)]};
 const result=cumulativeCounter(metric);
 assert.equal(result.total,400);assert.equal(result.coveredMs,10000);
 assert.deepEqual(result.history.map(x=>x.value),[null,200,400]);
 assert.equal(cumulativeCounter({...metric,id:'system.memory.total'}),null);
 assert.equal(cumulativeCounter({...metric,unit:'BYTES_PER_SECOND'}),null);
});
test('counter resets, missing observations and long gaps never fabricate transferred bytes',()=>{
 const metric={id:'disk.device.write.total',unit:'BYTES',history:[at(T0,100),at(T0+5000,200),at(T0+10000,0),at(T0+15000,20),at(T0+20000,null,'UNAVAILABLE'),at(T0+25000,90),at(T0+50000,500),at(T0+55000,600)]};
 const result=cumulativeCounter(metric);
 assert.equal(result.total,220);assert.equal(result.coveredMs,15000);
 assert.deepEqual(result.history.map(x=>x.value),[null,100,null,120,null,null,null,220]);
 assert.equal(cumulativeCounter({...metric,history:[at(T0,100)]}).total,null);
});


test('GPU device chooser uses observed model names with stable IDs',async()=>{
 const {metricDeviceLabel}=await import('./chartModel.js');
 assert.equal(metricDeviceLabel([{id:'gpu.card1.load',label:'card1 · Example GPU GPU busy'}],'gpu.card1'),'card1 · Example GPU');
 assert.equal(metricDeviceLabel([],'gpu.card9'),'gpu.card9');
});
