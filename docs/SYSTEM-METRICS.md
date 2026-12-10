# Read-only system telemetry

The shared collector records current values every five seconds into the dashboard's bounded telemetry buffers. No package installation, sensor configuration, privileged operation, GPU workload or synthetic benchmark runs while monitoring.

Scope defaults to `UNKNOWN`. Set `dashboard.telemetry.scope=HOST` only in private deployment properties when the application really reads the intended host's `/proc`, `/sys` and filesystem namespace. Reading these paths inside a container does not establish host scope. JVM observations remain separately named `runtime.*`.

| Observation | Source and meaning |
| --- | --- |
| CPU busy | First eight aggregate `/proc/stat` counters; differences between observations, without adding guest counters again |
| RAM | `/proc/meminfo`; available is `MemAvailable`, used is total minus available; no substitution from `MemFree` |
| Swap | `SwapTotal` and total minus `SwapFree` |
| Root capacity | Java FileStore for `/`; usable space can differ from raw free space due to filesystem reservations |
| Interface traffic | `/sys/class/net/*/statistics/{rx_bytes,tx_bytes}`; each interface displayed independently, including loopback |
| Block I/O | `/sys/block/*/stat` sectors read/written multiplied by 512; loop/RAM devices excluded; no summed total across stacked devices |
| AMD GPU | Standard DRM VRAM/busy sysfs fields and GPU hwmon temperature, average power and fan RPM |
| NVIDIA GPU | Fixed `/usr/bin/nvidia-smi` read-only query, two-second timeout and 8 KiB output bound; memory MiB converted to bytes; fan is percentage, not RPM |
| Sensors | Standard Linux hwmon temperature, fan and average-power inputs; no personal hardware model or paths in source |

A `.total` I/O metric is the device's raw byte counter. A `.rate` metric is the counter difference divided by actual monotonic elapsed seconds. The first reading, reset, changed device identity, invalid value, missing input, or interval over 15 seconds yields unavailable rate. Missing inputs clear their baseline; a returning device does not bridge an observation gap. Disappeared sources explicitly report unavailable instead of preserving a live-looking value.

The collector samples at most 16 interfaces, 16 non-loop/RAM block devices, four AMD GPUs, four NVIDIA rows, and eight hwmon groups (four temperatures, four fans and two power inputs per group). Directory inspection is bounded to 128 entries per directory, reads are bounded, and source registration is capped at 240 (leaving room for runtime/AI providers under the 256-source API limit) for the lifetime of a collector. New sources beyond that cap require a dashboard restart; no unbounded history or recursive scan is created. Discovery ordering is lexical. Kernel device names are displayed as labels, not machine-specific models.

DRM GPU IDs use `gpu.card0` through `gpu.card99`. NVIDIA query indices use `gpu.card100` through `gpu.card199` to avoid collisions on mixed-vendor hosts. Optional fields remain unavailable if the driver does not expose them. No GPU/sensor support also has an explicit unavailable status metric.


GPU labels include detected model names when available. AMD names come from the
installed libdrm device/revision database, with sysfs product names or a fixed
read-only PCI lookup as alternatives. NVIDIA names come from the same bounded
`nvidia-smi` query as its readings. Metric IDs remain stable; no particular host's
GPU identity is embedded in source or defaults.
