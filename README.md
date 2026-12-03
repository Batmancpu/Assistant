# Friday

Friday by Mangaloads is an offline English voice assistant in development for the Oppo Reno 10 5G (ColorOS 15). This release provides biometric-protected foreground speech previews for supported app, settings and Clock handoffs. Capture starts only when you tap Start listening. Review the matched action and tap its button to request the handoff. Wake detection, background capture and network permissions are absent.

[Download the signed APK from GitHub Releases](https://github.com/Batmancpu/Assistant/releases). To track it in Obtainium, use `https://github.com/Batmancpu/Assistant`. Friday uses `com.mangoloads.siri`, so install it as a new app and re-add the repository in Obtainium if it still tracks `com.mangoloads.assistant`. Android preserves the older app and its data separately. Friday does not migrate data from the old benchmark.

Install the [B3 offline model ZIP](https://github.com/Batmancpu/Assistant/releases/tag/v0.0.3) once. In Friday, unlock, choose the ZIP, and tap **Install selected model pack** after returning from the picker. Compatible updates reuse the installed files. See [the master directive](docs/FRIDAY_MASTER_IMPLEMENTATION.md), [engineering](docs/ENGINEERING.md), and [model provenance](docs/MODELS.md).
