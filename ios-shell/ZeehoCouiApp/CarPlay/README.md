# ZeehoCouiApp CarPlay native chain

Migrated from /tmp/CarWithin-upstream at commit 98a21ab9288b5f5bec28f3d5be730fecdfe8bb3a.
The current chain publishes the iAP2 virtual accessory through DirectAccessoryTransport, runs SameDeviceProbe authentication and starts the RTSP/Pair-Verify/CarPlayMediaSession media path. `CarPlaySessionController.shared` is the integration facade.

## Facade

- `start(options: [String:String]) -> Bool`: options include `address`, `ssid`, `password`, `port`, `width`, `height`, `fps`, `codec`, `audio`, `deviceID`, and `name`. It requires an MFi accessory identity in Keychain.
- `stop() -> Bool`
- `openPreview() -> UIView` / `previewView`: attach to Compose UIView factory.
- `onState: ((Phase, String) -> Void)?`, where Phase raw values are `Idle`, `Starting`, `Connected`, `Streaming`, `Stopping`, `Failed`.
- `onLog: ((String) -> Void)?`
- `onInstrumentVideo: ((Data, VideoCodec, Bool) -> Void)?`: decoded protocol output is Annex-B access unit, codec, random-access flag.

## Xcode integration required

Add all `.swift` files, `DirectAccessoryTransport.m`, `TDSCarKitCrypto.c`, `DirectAccessoryTransport.h`, `TDSCarKitCrypto.h`, and `CarPlay-Bridging-Header.h` to the ZeehoCouiApp target. Set `SWIFT_OBJC_BRIDGING_HEADER` to `ZeehoCouiApp/CarPlay/CarPlay-Bridging-Header.h` (or the equivalent project relative path). Link Network, AVFoundation, UIKit, Security, CryptoKit, CoreMedia, VideoToolbox, and CommonCrypto frameworks as required by the copied upstream files.

Licensing notices are in `Licenses/`; the media, audio, screen, pairing and capability files retain their upstream GPL-3.0-or-later headers.

Protocol notes: Pair-Verify M4 is returned in plaintext; the control cipher is installed only after sending M4. Every subsequent RTSP request and response is framed through ControlCipher. Buffered parser bytes are drained after the cipher switch, and media listeners bind to the RTSP peer IPv4 address.

The controller invokes `onInstrumentVideo` on the main queue for each access unit; the callback is the integration boundary for the vehicle instrument sink. The CarPlay directory does not invent a vehicle protocol or silently discard frames when no sink is installed.
