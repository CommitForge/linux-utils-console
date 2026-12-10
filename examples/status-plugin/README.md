# Independently built example plugin

This standalone Maven project depends only on the public `dashboard-api` artifact.
It returns an explicitly synthetic sample; it does not collect host information.

From the dashboard project root:

```sh
./mvnw install
./mvnw -f examples/status-plugin/pom.xml package
```

The `META-INF/services` entry supports Java ServiceLoader discovery. A separately
compiled verifier is in `verification/VerifyPlugin.java`; compile against the API
JAR and run with the API JAR and this plugin JAR on the classpath.

The packaged host uses Spring Boot PropertiesLauncher. Load a trusted external
JAR at startup with `-Dloader.path=/path/to/status-plugin.jar` before `-jar` and
`--dashboard.plugins.allowlist=example.status` after the application JAR.
Providers declare `@DashboardExtension("example.status")`; the host checks this
identity before constructing an allowlisted provider. An empty allowlist does
not construct providers. Java plugins remain trusted code with host privileges;
classpath access is not a sandbox.

The local launcher accepts `install --plugins-dir /path/to/trusted-plugins`.
It pins the reviewed flat JAR set and hashes in private state, rejects links and
files writable by others, ignores unreviewed additions, and clears inherited
loader options. Reinstall after an intended plugin change. `--no-plugins`
disables external JARs. The allowlist remains separate private Spring settings.
The synthetic example is a compatibility fixture, never a live hardware sensor.

The project boundaries are ordinary Maven modules with a small public Java API.
JPMS is deliberately not required: Spring/classpath plugin discovery uses
reflection, and isolated Maven modules already let clients and providers be
built and reviewed separately without opening unrelated implementation packages.
