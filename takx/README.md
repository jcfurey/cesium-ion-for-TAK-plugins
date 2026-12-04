# Cesium ion for TAKX

The desktop plugin uses TAKX's native 3D Tiles renderer. It opens public or
MANET-hosted `tileset.json` URLs and can sign in to Cesium ion Cloud to open an
ion-hosted 3D Tiles asset by ID. The ion sign-in lasts for the plugin session.

## Build and install

Use a JDK 17 or newer and an assembled TAKX 5.8.1 runtime. From the repository
root, run these commands with `TAKX_INSTALL_DIR` set to the runtime containing
`load/`, `lib/`, and `modules/`. The build defaults to the sibling `TAKX`
checkout's `deployment/bin/` directory.

```sh
./core/gradlew -p takx build :ion-client-java:test
./core/gradlew -p takx install
```

The build produces `takx/build/libs/CesiumIon-TAKX-0.1.0-SNAPSHOT.jar`. The
install task copies it to the selected runtime's `plugins/` directory.

In TAKX, open **Plugins → Plugins manager**, select **Cesium ion**, and start
it. Enter a credential-free `tileset.json` URL reachable from TAKX, or sign in
with the browser and enter an ion-hosted 3D Tiles asset ID. Navigate the globe
to the tileset's coverage area.

Google Photorealistic 3D Tiles require a live renderer that respects Google's
cache policy. TAKX 5.8.1's native renderer writes streamed tiles to disk, so
this build supports ion-hosted 3D Tiles and authorized tileset URLs.

## Background: WinTAK

An earlier prototype found that WinTAK's built-in 3D engine cannot display
Google Photorealistic 3D Tiles: hierarchy traversal worked, but leaf content
failed to load. The write-up prepared for the TAK product team is in
[`docs/wintak-google-3d-tiles-findings.docx`](docs/wintak-google-3d-tiles-findings.docx),
with a summary in [`../docs/architecture-and-plan.md`](../docs/architecture-and-plan.md)
(section 4).
