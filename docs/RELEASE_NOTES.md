Friday v0.0.30 — thin updates and offline recovery

- First fixed full installer: v0.0.29. Install and open it once to provision both model packs. Existing compatible installations update in place without re-downloading unchanged model weights.
- This release omits both model archives from the APK; two independently downloadable matching recovery ZIPs are included as separate non-APK assets.
- The workflow verifies the pinned full installer digest and signer and byte-compares both models and metadata, runs the existing exact acoustic gates, then removes the temporary model archives before APK compilation. Signed APK verification requires zero embedded bootstrap archives in thin mode.
- Fresh thin installation and missing-model recovery choose speech then wake model in setup, with verified local import.
- No model weight, runtime, app identity, signer, permissions or personal data changes.

Background command reliability remains under repair. Actual thin upgrade and recovery on the reference phone are not yet physically tested. Do not uninstall or downgrade an existing installation.