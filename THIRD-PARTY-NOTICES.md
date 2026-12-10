# Third-party notices

Original Linux Utils Console source is licensed under GPL-3.0-only.
Copyright (c) 2026 Linux Utils Console contributors. See [LICENSE](LICENSE).
Third-party code retains its own copyright and license; the project license
does not replace those notices.

* The Maven wrapper (`mvnw`) is Apache Maven Wrapper 3.3.4, Apache-2.0.
  Its original header is retained. The wrapper downloads Apache Maven separately.
* Spring Boot / Spring Framework / Spring Security are Apache-2.0 projects.
  Their packaged JARs retain their own license/notice resources.
* React and React DOM are MIT-licensed by Meta Platforms, Inc. and affiliates.
* Vite is MIT-licensed. Its build-time dependency tree has its own notices.
* Java, Node.js, Docker, LinuxUtils, Ollama and any downloaded models or service
  images are separately installed products, not relicensed by this repository.
  Model and image licenses must be reviewed independently.

The `licenses/` directory preserves the Maven wrapper license and the notices
for bundled React runtime code. Dependency versions are recorded in the Maven
POMs and `ui/package-lock.json`. Packaging third-party binaries or images may
require additional license/notice material. Publish the reviewed source first;
review binary distributions and their complete dependency notices separately.
