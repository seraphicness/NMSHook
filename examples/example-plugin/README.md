# NMSHook example plugin

A complete Paper plugin that uses NMSHook:

- [`ExamplePlugin`](src/main/java/dev/seraphicness/nmshook/example/ExamplePlugin.java) — lambda hooks:
  BEFORE (`MinecraftServer#tickServer`), cancellable BEFORE with a `filter` (`isHardcore`), AFTER on
  constructors (`ItemStack.<init>`), and unregistering a hook through its `HookHandle`.
- [`ServerMixin`](src/main/java/dev/seraphicness/nmshook/example/ServerMixin.java) — a Mixin with
  `@ModifyReturnValue` (`getMotd`) and `@WrapOperation` (`getServerVersion`).
- [`build.gradle.kts`](build.gradle.kts) — paperweight-userdev for Mojang-named server classes, the API as
  `compileOnly` and the annotation processor that checks the Mixin at compile time.
- [`paper-plugin.yml`](src/main/resources/paper-plugin.yml) — the dependency on NMSHook.

## Build

```bash
cd examples/example-plugin
../../gradlew build          # build/libs/nmshook-example-1.0.0.jar
```

This build uses the NMSHook sources of this repository (`includeBuild("../..")` in
`settings.gradle.kts`). In your own plugin, depend on the published artifacts instead:

```kotlin
compileOnly("com.github.seraphicness.NMSHook:nmshook-api:TAG")
annotationProcessor("com.github.seraphicness.NMSHook:nmshook-processor:TAG")
```

## Self-test

Started with `-Dnmshook.selftest=true`, the plugin checks every hook after 40 ticks, writes
`plugins/NMSHookExample/selftest.txt` and stops the server. [`../integration-test.sh`](../integration-test.sh)
does this on a freshly downloaded Paper server, and the **Integration** workflow runs it on every push:

```
PASS lambda BEFORE tickServer (ticks=40)
PASS mixin @ModifyReturnValue getMotd (A Minecraft Server [NMSHook])
PASS mixin @WrapOperation getServerVersion (26.1.2+nmshook)
PASS lambda cancellable BEFORE + filter isHardcore (before=false forced=true)
PASS unregister restores isHardcore (value=false)
PASS lambda AFTER ItemStack.<init> (constructed=3)
RESULT PASS
```
