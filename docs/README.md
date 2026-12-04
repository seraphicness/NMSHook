# NMSHook Documentation

| Document | For | Contents |
|---|---|---|
| [Getting started](getting-started.md) | Plugin developers | Add the dependency, `paper-plugin.yml`, your first hook |
| [Lambda API](lambda-api.md) | Plugin developers | `NMSHookLib.hook()`, `HookContext`, BEFORE / AFTER / REPLACE / THROW, filters |
| [Mixin API](mixin-api.md) | Plugin developers | Every annotation with its exact handler signature |
| [Finding targets](targeting.md) | Plugin developers | Method names, descriptors, INVOKE targets, local variable slots |
| [Lifecycle](lifecycle.md) | Plugin developers | When to register, `HookHandle`, automatic cleanup, reloads |
| [Server setup](server-setup.md) | Server owners | Installation, `-javaagent`, `/nmshook`, `config.yml` |
| [Troubleshooting](troubleshooting.md) | Everyone | Error messages and what to do about them |
| [Store listing](listing.md) | Maintainers | Description and tags for Hangar / Modrinth / GitHub |
| [Example plugin](../examples/example-plugin) | Plugin developers | A complete Paper plugin with lambda hooks and a Mixin (also the CI integration test) |
