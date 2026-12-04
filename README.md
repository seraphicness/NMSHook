# NMSHook

[![JitPack](https://jitpack.io/v/seraphicness/NMSHook.svg)](https://jitpack.io/#seraphicness/NMSHook)
![Paper](https://img.shields.io/badge/Paper-26.1%20–%2026.3-blue)
![Java](https://img.shields.io/badge/Java-25-orange)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

**Mixin-style runtime hooks into Paper server internals — no server patches, no forks.**

NMSHook lets Paper plugins change how the Minecraft server itself behaves. Hooks are written with
Mixin-like annotations or a lambda builder and applied at runtime with ByteBuddy, from a normal plugin.

📖 **[Documentation](docs/README.md)** ·
[Getting started](docs/getting-started.md) ·
[Lambda API](docs/lambda-api.md) ·
[Mixin API](docs/mixin-api.md) ·
[Finding targets](docs/targeting.md) ·
[Server setup](docs/server-setup.md) ·
[Troubleshooting](docs/troubleshooting.md) ·
[Example plugin](examples/example-plugin)

## Features

- **Type-safe NMS access** — Reference NMS classes as `Class<?>` directly. No string-based reflection.
- **Non-invasive** — Plugin-only installation. No server core patches.
- **Annotation API** — `@Inject` (HEAD / TAIL / INVOKE / FIELD, with `@Local` capture), `@Overwrite`,
  `@ModifyArg`, `@Redirect` (calls and field accesses), `@WrapOperation` (chainable between plugins),
  `@ModifyConstant`, `@ModifyVariable`, `@ModifyReturnValue`, `@Shadow` (fields and methods).
- **Lambda API** — Fluent builder for quick, inline hooks: BEFORE / AFTER / REPLACE / THROW, constructors,
  filters (`filter(...)`, `instanceOf(...)`) and checked accessors (`ctx.arg(2, float.class)`).
- **Overload selection** — Pick one overload with a JVM descriptor or parameter types; `"hurt|hurtServer"`
  picks the first name that exists.
- **Compile-time checks** — Optional annotation processor turns wrong names and handler signatures into
  compiler errors.
- **Fail-fast validation** — Wrong names, descriptors, missing calls or bad handler signatures are rejected
  at registration with a message that lists close candidates.
- **Automatic cleanup** — Hooks of a plugin are removed when it is disabled (even without `owner(...)`),
  and methods left without hooks get their original bytecode back.
- **Isolation** — A throwing hook never breaks the NMS method; after N consecutive failures it is disabled.
- **Low overhead** — Inactive methods cost one flag check; handlers are reached through constant call sites.
- **Diagnostics** — `/nmshook` lists hooks with call counts, timings and failures; enable/disable at runtime;
  `trace` logs live calls, `conflicts` shows competing Mixins, `dump` writes a bytecode diff of a class.
- **Thread-safe** — Per-thread Mixin instances, lock-free dispatch; declared `folia-supported`.
- **Tested on real servers** — CI starts Paper 26.1.2, 26.2 and 26.3 with the example plugin and checks
  every hook kind it uses.

## Requirements

- Java 25+
- Paper 26.1 – 26.3
- ByteBuddy 1.18+ (bundled)

## Installation (server owners)

1. Paper **26.1 – 26.3**, Java **25+**.
2. Put `NMSHook-<version>.jar` in `plugins/`.
3. Recommended — start the server with NMSHook as a Java agent (avoids a harmless JVM warning):

   ```bash
   java -javaagent:plugins/NMSHook-<version>.jar -jar paper.jar --nogui
   ```

Manage hooks in game with `/nmshook` (permission `nmshook.admin`). Details: [Server setup](docs/server-setup.md).

## Usage (plugin developers)

### 1. Dependency

```kotlin
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("com.github.seraphicness.NMSHook:nmshook-api:TAG") // TAG = release tag, e.g. v0.1.0
}
```

Use `compileOnly` — **never shade the API**; the classes come from the NMSHook plugin at runtime.
To reference NMS classes such as `ServerPlayer` at compile time, add
[paperweight-userdev](https://docs.papermc.io/paper/dev/userdev/) **without `reobfJar`** (Paper 26.x runs
with Mojang names and no longer remaps plugins):

```kotlin
plugins { id("io.papermc.paperweight.userdev") version "2.0.0-beta.24" }
dependencies { paperweight.paperDevBundle("26.1.2.build.+") }
```

Maven setup and details: [Getting started](docs/getting-started.md).

### 2. paper-plugin.yml

```yaml
dependencies:
  server:
    NMSHook:
      load: BEFORE
      required: true
      join-classpath: true
```

(classic `plugin.yml`: `depend: [NMSHook]`)

### 3. Register hooks in `onEnable`

**Lambda**

```java
@Override
public void onEnable() {
    HookHandle handle = NMSHookLib.hook()
            .owner(this)
            .target(ServerPlayer.class)
            .method("hurtServer")
            .params(ServerLevel.class, DamageSource.class, float.class)   // optional: one overload only
            .at(HookPoint.BEFORE)
            .cancellable(true)
            .listener(ctx -> {
                float damage = ctx.getArg(2);
                if (damage > 20f) ctx.cancel();
            })
            .register();
}
```

**Mixin**

```java
@NMSMixin(target = ServerPlayer.class)
public abstract class ServerPlayerHook {

    @Shadow private float lastSentHealth;          // copied from / written back to the player
    @Shadow abstract boolean isSpectator();        // forwarded to the real method

    // declaring the target's parameters selects that overload
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void onHurt(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (lastSentHealth <= 5f || isSpectator()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }

    @ModifyArg(method = "hurtServer", index = 2)
    private float halve(float damage) {
        return damage * 0.5f;
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;discard()V"))
    private void keep(Entity entity) { }

    @ModifyReturnValue(method = "isInvulnerableTo")
    private boolean never(boolean original) {
        return false;
    }
}
```

```java
NMSHookLib.registerMixin(ServerPlayerHook.class, this);
```

No `onDisable` code is needed: when your plugin is disabled, its hooks are removed and the original
server code is restored. Mistakes (wrong name, descriptor, signature) throw `HookTargetException` at
registration with an explanation. Full reference: [Lambda API](docs/lambda-api.md), [Mixin API](docs/mixin-api.md).

## Annotations

| Annotation | Description |
|---|---|
| `@NMSMixin(target, priority)` | Declares a hook class targeting an NMS class |
| `@Inject(method, at)` | Runs code at `HEAD`, `TAIL`/`RETURN`, or at an `INVOKE` inside the method |
| `@Overwrite(method?)` | Replaces the target method (overload = handler signature) |
| `@ModifyArg(method, index)` | Modifies one argument before the method runs |
| `@Inject(method, at = @At("FIELD", target, opcode))` | Runs code before/after a field access |
| `@Redirect(method, at = @At("INVOKE" / "FIELD", target))` | Replaces a call or field access inside the method |
| `@WrapOperation(method, at)` | Wraps a call or field access; `Operation.call(...)` runs the original. Chains across plugins |
| `@ModifyConstant(method, constant = @Constant(...))` | Changes a constant (`int`, `long`, `float`, `double`, `String`) |
| `@ModifyVariable(method, index, at = LOAD/STORE)` | Modifies a local variable |
| `@ModifyReturnValue(method)` | Modifies the returned value |
| `@Shadow` | Field: copied from / written back to the target. Abstract method: forwarded to the target |
| `@Local(index)` | `@Inject` INVOKE / FIELD handler parameter: reads a local variable of the target |

`method` accepts a name (`"tick"`), parameters (`"hurt(F)"`), a full descriptor (`"hurt(F)Z"`), alternatives
(`"hurt|hurtServer"`) or `"<init>"` (constructors, `@Inject` TAIL only).
`@At` supports `ordinal` (which occurrence, 0-based), `shift` (`BEFORE` / `AFTER`, INVOKE / FIELD) and
`opcode` (FIELD).

Add `annotationProcessor("com.github.seraphicness.NMSHook:nmshook-processor:TAG")` to check all of this
at compile time.

## Lambda Hook Points

| HookPoint | Description |
|---|---|
| `BEFORE` | Runs before the method. Can change arguments and cancel execution. |
| `AFTER` | Runs after the method. Can modify the return value. |
| `REPLACE` | Replaces the method entirely. Original code does not run. |
| `THROW` | Runs when the method throws. Can replace or (cancellable) swallow the exception. |

`method("<init>")` hooks constructors (AFTER only). `filter(ctx -> ...)` and `instanceOf(Class)` restrict
when the listener runs.

## Validation

Problems are reported when you register, not when the hook silently fails to fire:

```
HookTargetException: Hook ServerPlayer#hurt: net.minecraft.server.level.ServerPlayer#hurt does not exist.
  Did you mean: hurtServer? (Paper 26.x runs with Mojang names; check the name for this Minecraft version.)
```

- Missing method → close names; inherited method → the class that declares it; wrong descriptor → all overloads
- Ambiguous name → warning listing the overloads (the hook applies to all of them)
- `@At("INVOKE")` target not found → the calls the method actually makes
- Handler signature mismatch, `ordinal` out of range, abstract/native targets
- If the JVM rejects the transformed class, the registration is rolled back and the error is thrown

At runtime, values of the wrong type (`setArg`, `setReturnValue`, Redirect results) are rejected before
they reach NMS code, and counted as hook failures.

## Diagnostics

`/nmshook` (permission `nmshook.admin`, default op):

| Command | |
|---|---|
| `/nmshook` | Summary |
| `/nmshook list [filter]` | Hooks with owner plugin, calls, avg time, failures (filter: plugin / class / method) |
| `/nmshook info <id>` | Details of one hook |
| `/nmshook enable <id>` / `disable <id>` | Toggle a hook (enable also resets its failure counter) |
| `/nmshook trace <id> [n\|off]` | Log the next `n` calls of a hook: arguments, result, exception |
| `/nmshook conflicts` | Mixins competing for the same method or instruction |
| `/nmshook dump [class]` | Instrumented classes / write original, instrumented and a bytecode diff of one class |
| `/nmshook profile on\|off\|reset` | Per-hook timing |
| `/nmshook debug on\|off` | Bytecode dump + slow-phase logging |
| `/nmshook reload` | Reload `config.yml` |

`plugins/NMSHook/config.yml`:

```yaml
failure-threshold: 10     # disable a hook after N consecutive exceptions (0 = never)
strict-conflicts: false   # reject conflicting Mixins instead of only warning
profiling: false          # per-hook timing
debug: false              # dump transformed classes to plugins/NMSHook/debug/
slow-threshold-ms: 1.0
```

## Performance

Cost per call of a trivial method (`int add(int, int)`), JMH, JDK 25, one thread
(`./gradlew :nmshook-bench:jmh`, or **Actions → Benchmark**):

| | ns/call |
|---|---|
| Not instrumented | 0.6 |
| Instrumented, no active hook | 1.3 |
| One empty BEFORE lambda hook | 7.8 |
| BEFORE + AFTER lambda hooks | 14.9 |
| Mixin `@Inject` HEAD | 59 |
| Mixin `@Redirect` | 54 |
| Mixin `@WrapOperation` | 98 |

Numbers are from one machine and vary between runs by ±30 %; compare against `Not instrumented` from the
same run. Mixin handlers cost more than lambdas: each call looks up the per-thread Mixin instance and builds the
handler's argument array (and `CallbackInfo`), and `@Shadow` fields add a copy in and out.

## Architecture

```
Your Plugin
  │
  ├── @NMSMixin / NMSHookLib.hook()    ← user-facing API (nmshook-api)
  │
NMSHook (nmshook-plugin)               Paper glue: /nmshook, config, plugin-disable cleanup
  │
  ├── nmshook-core       Engine: sites, registration, validation, dispatch
  ├── nmshook-api        Shared kernel: annotations, callbacks, MethodSelector, HookHandle
  ├── nmshook-hook       Hook domain: definitions, executor (isolation, circuit breaker, stats)
  ├── nmshook-mixin      Mixin domain: parsing, handler adapter, @Shadow
  ├── nmshook-transform  Transform domain: class plans, Advice, invokedynamic points, bootstrap dispatcher
  ├── nmshook-agent      Agent domain: JVM Instrumentation lifecycle
  └── nmshook-resolver   Minecraft version detection

nmshook-processor        Annotation processor: compile-time checks of @NMSMixin classes (your build)
nmshook-bench            JMH dispatch benchmarks
examples/example-plugin  Example Paper plugin; with -Dnmshook.selftest=true the CI integration test
```

**Runtime flow:**

```
NMS method called
  → inlined NMSAdvice.enter(siteId)          flags[siteId] == 0 → nothing else happens
    → HookDispatcher.enter()                 [bootstrap CL, constant call site]
      → engine.onEnter() → REPLACE → BEFORE  [plugin CL]
  → original method (or skipped)
       └ rewritten instructions → invokedynamic → engine.onPoint()   (INVOKE / FIELD / Redirect / Modify*)
                                  → engine.onWrap()    (WrapOperation chain → original instruction)
  → inlined NMSAdvice.exit(siteId)
    → engine.onExit() → AFTER hooks → return value
    → engine.onThrow() → THROW hooks (when the method throws)
```

Each instrumented class has one *plan* (all its hooks). Every change re-transforms the class once from
its original bytecode, so the result does not depend on registration order, and removing the last hook
restores the original class.

## Building

```bash
./gradlew build                 # plugin jar: nmshook-plugin/build/libs/NMSHook-<version>.jar
./gradlew :nmshook-core:test    # instrumentation tests (retransform real classes in the test JVM)
./gradlew :nmshook-api:publishToMavenLocal   # API jar + sources + javadoc into ~/.m2
./gradlew :nmshook-bench:jmh    # JMH benchmarks (-PjmhInclude="lambda.*" for a subset)

# Example plugin + integration test on a real Paper server (downloads Paper; needs JAVA_HOME = JDK 25)
./gradlew :nmshook-plugin:shadowJar
(cd examples/example-plugin && ../../gradlew build)
examples/integration-test.sh 26.1.2
```

Requires JDK 25 (downloaded automatically by the Gradle toolchain resolver if missing).

### Releasing

Everything runs on GitHub — no local checkout needed:

1. Change `nmshookVersion` in `gradle.properties` (e.g. `0.2.0`) and merge it into `master`.
2. The **Release** workflow builds and tests with JDK 25, creates the tag `v0.2.0`, and publishes a GitHub
   release with `NMSHook-0.2.0.jar` (server plugin) and `nmshook-api-0.2.0.jar`.
   It can also be started by hand: **Actions → Release → Run workflow**.
3. The tag makes the API available on JitPack: `com.github.seraphicness.NMSHook:nmshook-api:v0.2.0`
   (the first request triggers the JitPack build, see `jitpack.yml`).

Every push to `master` and every pull request is built by **Actions → Build**; the plugin jar is attached
to the run as an artifact. **Actions → Integration** runs the example plugin's self-test on Paper 26.1.2,
26.2 and 26.3.

#### Maven Central

`nmshook-api` and `nmshook-processor` can also be published to Maven Central with
**Actions → Maven Central → Run workflow**. It needs a one-time setup:

1. An account on [central.sonatype.com](https://central.sonatype.com) and a verified namespace —
   `io.github.seraphicness` is verified through GitHub; `dev.seraphicness` needs a DNS record on
   `seraphicness.dev`. Set it as the repository **variable** `CENTRAL_GROUP`.
2. A user token (Account → Generate User Token) as the **secrets** `CENTRAL_TOKEN_USERNAME` /
   `CENTRAL_TOKEN_PASSWORD`.
3. A GPG key: `gpg --armor --export-secret-keys <id>` as the secret `SIGNING_KEY`, its passphrase as
   `SIGNING_PASSWORD`, and the public key on a keyserver
   (`gpg --keyserver keyserver.ubuntu.com --send-keys <id>`).

The workflow builds a signed bundle (`./gradlew centralBundle`) and uploads it; with `USER_MANAGED` you
press **Publish** on central.sonatype.com after checking the deployment.

The API can also be published to GitHub Packages with
`./gradlew :nmshook-api:publishAllPublicationsToGitHubPackagesRepository` (needs `GITHUB_ACTOR` /
`GITHUB_TOKEN`; consumers of GitHub Packages need a token too, so JitPack is the default).

## License

[MIT](LICENSE)
