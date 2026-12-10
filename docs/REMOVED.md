# Removed implementations

Restore the files below from commit `dbcd25a`. The removal commit is recorded
in this file's Git history.

| Path | Previous purpose | Reason |
|---|---|---|
| `dashboard-app/src/main/resources/static/app.js` | Early imperative dashboard entrypoint | Replaced by the integrated React app |
| `dashboard-app/src/main/resources/static/js/render.js` | Legacy DOM widgets | No remaining imports after React integration |
| `dashboard-app/src/main/resources/static/js/store.js` | Legacy widget store | Replaced by component state and common API client |
| `dashboard-app/src/main/resources/static/js/widget-model.js` | Old widget/graph model | Replaced by tested React chart model |
| `dashboard-app/src/test/js/widget-model.test.js` | Tests for the removed widget implementation | React model/browser tests cover the operational UI |

The shared authenticated API client remains in use by the React app and retains
its independent tests. Runtime output, private configuration and generated
Python caches are excluded from Git.


| Path | Restore from | Previous purpose | Reason |
|---|---|---|---|
| `scripts/webui-api.py` | `f35282a` | Thin WebUI Compose lifecycle adapter | Moved to `LinuxUtils/scripts/ai/local-agent/webui-api.py`; discovery uses the common implementation |
| `scripts/test_webui_api.py` | `f35282a` | WebUI adapter regression tests | Moved with its implementation into LinuxUtils; seven tests verified there before removal |

The removal commit can be found with `git log --diff-filter=D -- <path>` on the
private development history. Public snapshots may intentionally omit that older
history; retain the development repository when rollback access is needed.

- Duplicate JVM host CPU/free/total gauges retired in favor of the common Linux
  collector; JVM heap remains explicitly process-scoped. The preceding development
  history retains the previous collector.
