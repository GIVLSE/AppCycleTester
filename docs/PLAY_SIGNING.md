# Permanent Google Play upload signing

Workflow: .github/workflows/play-aab.yml

Runs on pushes to release/** branches and can also be launched manually from Actions > Sequmio Play signed AAB > Run workflow. Does not publish to Google Play automatically and does not sign pull-request builds. Every new release branch should inherit this workflow from main (or the latest release branch).

Configure the following repository Actions secrets **once**, using the original Sequmio upload-key backup, never a newly generated key:

- ACT_UPLOAD_KEYSTORE_B64: Base64 of the original JKS file, not the ZIP.
- ACT_UPLOAD_STORE_PASSWORD: original keystore password.
- ACT_UPLOAD_KEY_ALIAS: original key alias.
- ACT_UPLOAD_KEY_PASSWORD: original key password.

Expected upload certificate SHA-256:
6E:2E:49:1A:DB:BC:49:5D:19:F9:F2:C0:05:93:A5:09:24:A4:81:C4:FE:1C:C0:E9:9F:8F:88:2B:43:C0:86:37

The build job executes tests and builds an unsigned AAB without signing secrets. A separate signing job downloads the AAB, verifies the original key fingerprint, signs it, verifies the resulting certificate, signature and ZIP payload, deletes the temporary keystore, then uploads artifact **Sequmio-play-upload-aab**. Artifact retention is 30 days. No key or password is committed or uploaded as an artifact.

After first configuring secrets, manually run the workflow on the intended release branch or re-run that branch's failed signing workflow. For future releases, a push to a release branch triggers the workflow automatically. Only upload the signed artifact from a successful run of the exact intended commit. Keep the original encrypted/offline backup separately. Do not replace the key when changing chats.
