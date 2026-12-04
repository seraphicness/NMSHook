# Server setup

## Install

1. Use Paper **26.1 – 26.3** on **Java 25+**.
2. Put `NMSHook-<version>.jar` into `plugins/`.
3. Install the plugins that depend on it.

## Recommended: start NMSHook as a Java agent

```bash
java -javaagent:plugins/NMSHook-<version>.jar -jar paper.jar --nogui
```

The jar stays in `plugins/`; it is loaded both as an agent and as a plugin. As an agent it receives the
JVM's instrumentation at startup, so it never has to attach to the running JVM and the JVM prints no
warning.

Without `-javaagent`, NMSHook attaches itself once at startup and Java prints:

```
WARNING: A Java agent has been loaded dynamically ...
```

That is harmless. To hide it without `-javaagent`, add `-XX:+EnableDynamicAgentLoading`.
`-Xshare:off` is **not** needed.

## `/nmshook`

Permission `nmshook.admin` (default: op).

| Command | Description |
|---|---|
| `/nmshook` | Summary: hook count, instrumented classes, failure threshold, profiling/debug state |
| `/nmshook list [filter]` | All hooks: `#id KIND Class#method [owner plugin] calls, avg time, failures`. Filter by plugin, class or method name |
| `/nmshook info <id>` | Target, point, source (Mixin class / lambda), owner, priority, state, statistics |
| `/nmshook disable <id>` | Turn a hook off without unloading its plugin |
| `/nmshook enable <id>` | Turn it on again; also resets its consecutive-failure counter |
| `/nmshook profile on\|off\|reset` | Measure per-hook execution time / reset statistics |
| `/nmshook trace <id> [n\|off]` | Log the next `n` calls (default 10) of a hook to the console: arguments, return value, exception, time |
| `/nmshook conflicts` | Mixins that compete for the same method or instruction (see `strict-conflicts`) |
| `/nmshook dump` | Instrumented classes |
| `/nmshook dump <class>` | Write `original.class`, `instrumented.class` and `diff.txt` (instruction diff per changed method) to `plugins/NMSHook/dump/<class>/` |
| `/nmshook debug on\|off` | Dump transformed classes and log slow hooks |
| `/nmshook reload` | Re-read `config.yml` |

Call counts are always recorded; execution times only while profiling (or debug) is on.

## config.yml

`plugins/NMSHook/config.yml`:

```yaml
# A hook that throws this many times in a row is disabled (re-enable with /nmshook enable <id>).
# 0 = never disable.
failure-threshold: 10

# Reject a Mixin that conflicts with an already registered one (two @Overwrite of one method, two
# @Redirect of one call, a @Redirect and a @WrapOperation of one call...) instead of only logging a warning.
# Current conflicts: /nmshook conflicts
strict-conflicts: false

# Record per-hook execution time (shown by /nmshook list).
profiling: false

# Dump transformed classes to plugins/NMSHook/debug/ and log slow hook phases.
# Also enabled by the JVM flag -Dnmshook.debug=true
debug: false

# Slow-phase threshold for debug logging, in milliseconds.
slow-threshold-ms: 1.0
```

## Debug dumps

With debug on, every class NMSHook transforms from then on is written to `plugins/NMSHook/debug/` as a
`.class` file. Open it with `javap -c` or an IDE to see exactly what was injected.

`/nmshook dump <class>` does the same for one class at any time, without debug mode, and also writes a
readable diff of the changed methods:

```
@@ getMotd()Ljava/lang/String; @@
  INVOKESTATIC net/kyori/adventure/text/serializer/legacy/LegacyComponentSerializer.legacySection()L...;
  ALOAD 0
  GETFIELD net/minecraft/server/MinecraftServer.motd : Lnet/kyori/adventure/text/Component;
  INVOKEINTERFACE net/kyori/adventure/text/serializer/legacy/LegacyComponentSerializer.serialize(...)Ljava/lang/String;
+ ALOAD 0
+ INVOKEDYNAMIC nmshook(Ljava/lang/String;Lnet/minecraft/server/MinecraftServer;)Ljava/lang/String; [dev/seraphicness/nmshook/transform/HookDispatcher.bootstrap, 5, 4, 1]
  ARETURN
```

(a `@ModifyReturnValue` on `getMotd`). Method-level hooks (BEFORE / AFTER / `@Inject` HEAD...) also move the
method's local variables to other slots, so their diffs show many changed `LOAD`/`STORE` lines.

## Folia

The plugin declares `folia-supported: true`: dispatch is lock-free and per-thread, and hooks run on
whatever region thread calls the hooked method. Call counters are plain (not atomic) fields, so on many
threads `/nmshook list` shows approximate counts. Folia support is not covered by the CI integration test,
which runs on Paper.
