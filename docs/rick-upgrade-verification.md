# Rick Android upgrade verification

This branch does not publish a release. It builds an encrypted APK candidate only when its package, signer, ABI, and permissions match the published 1.26.1 baseline and its version is newer. Release delivery also requires an in-place upgrade test retaining synthetic model, verification marker, and preference files on an emulator. Do not uninstall the existing app or clear its data to install a candidate.
