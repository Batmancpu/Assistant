# Friday

Friday by Mangaloads is an offline English voice assistant in development for Oppo Reno 10 5G and ColorOS 15. It offers foreground speech previews, physical app/settings/Clock handoffs, optional wake trials, encrypted aggregate practice and physical communication handoffs. Check [device acceptance and capability status](docs/DEVICE_ACCEPTANCE.md).

Install the [latest signed APK](https://github.com/Batmancpu/Assistant/releases/latest) or add `https://github.com/Batmancpu/Assistant` to Obtainium. Friday uses `com.mangoloads.siri`. The old `com.mangoloads.assistant` benchmark is a separate install and has no automatic data migration.

The initial APK includes ASR and Hey Friday weights. Friday verifies and copies them automatically on first launch. No separate model import is needed. Compatible updates reuse installed models and local practice data.

See [the master directive](docs/FRIDAY_MASTER_IMPLEMENTATION.md), [engineering](docs/ENGINEERING.md) and [model provenance](docs/MODELS.md).
