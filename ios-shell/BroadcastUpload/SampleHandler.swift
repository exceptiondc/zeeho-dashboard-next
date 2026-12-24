import AVFoundation
import Foundation
import Network
import ReplayKit
import VideoToolbox
import os

private enum ScreenCastShared {
    private static let defaultGroup = "group.io.github.lswlc33.zeehocoui.ios"
    private static let stateKey = "zeehocoui.screen-cast.state.v1"
    private static let commandKey = "zeehocoui.screen-cast.command.v1"
    private static let logKey = "zeehocoui.screen-cast.log.v1"
    private static let logLock = NSLock()

    static func log(_ event: String, count: Int? = nil) {
        guard let defaults else { return }
        logLock.lock()
        defer { logLock.unlock() }
        var rows: [[String: Any]] = []
        if let text = defaults.string(forKey: logKey),
           let loaded = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [[String: Any]] {
            rows = loaded
        }
        var row: [String: Any] = ["event": event, "at": Int64(Date().timeIntervalSince1970 * 1000)]
        if let count { row["count"] = count }
        rows.append(row)
        if let data = try? JSONSerialization.data(withJSONObject: Array(rows.suffix(100))) {
            defaults.set(String(decoding: data, as: UTF8.self), forKey: logKey)
            defaults.synchronize()
        }
    }

    private static var defaults: UserDefaults? {
        for identifier in candidates {
            if FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier) != nil {
                return UserDefaults(suiteName: identifier)
            }
        }
        return nil
    }

    private static var candidates: [String] {
        var result = [defaultGroup]
        var url = Bundle.main.bundleURL
        if url.pathExtension == "appex" {
            url = url.deletingLastPathComponent().deletingLastPathComponent()
        }
        if let host = Bundle(url: url) {
            if let explicit = host.object(forInfoDictionaryKey: "ZeehoAppGroupIdentifier") as? String, !explicit.isEmpty {
                result.append(explicit)
            }
            if let groups = host.object(forInfoDictionaryKey: "ALTAppGroups") as? [String] {
                result.append(contentsOf: groups)
            }
        }
        return result
    }

    static func publish(_ state: String) {
        guard let defaults else { return }
        log(state)
        defaults.set(state, forKey: stateKey)
        defaults.synchronize()
    }

    static func stopRequested(after timestamp: Double) -> Bool {
        guard let defaults, let data = defaults.data(forKey: commandKey),
              let command = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              command["action"] as? String == "stop",
              let createdAt = command["createdAt"] as? Double,
              createdAt >= timestamp else { return false }
        return true
    }

    static func clearCommand() {
        defaults?.removeObject(forKey: commandKey)
        defaults?.synchronize()
    }
}

final class SampleHandler: RPBroadcastSampleHandler {
    private let server = ReplayCastServer()
    private var commandTimer: DispatchSourceTimer?
    private var startedAt = 0.0

    override func broadcastStarted(withSetupInfo setupInfo: [String : NSObject]?) {
        startedAt = Date().timeIntervalSince1970
        ScreenCastShared.publish("starting")
        startCommandTimer()
        server.start { [weak self] error in
            if let error {
                ScreenCastShared.publish("failed")
                self?.finishBroadcastWithError(error)
            } else {
                ScreenCastShared.publish("active")
            }
        }
    }

    override func broadcastPaused() {
        server.setPaused(true)
        ScreenCastShared.publish("paused")
    }

    override func broadcastResumed() {
        server.setPaused(false)
        ScreenCastShared.publish("active")
    }

    override func broadcastFinished() {
        stopCommandTimer()
        server.stop()
        ScreenCastShared.publish("stopped")
    }

    private func startCommandTimer() {
        stopCommandTimer()
        let timer = DispatchSource.makeTimerSource(queue: DispatchQueue.global(qos: .utility))
        timer.schedule(deadline: .now() + .milliseconds(500), repeating: .milliseconds(500))
        timer.setEventHandler { [weak self] in
            guard let self, ScreenCastShared.stopRequested(after: self.startedAt) else { return }
            ScreenCastShared.clearCommand()
            DispatchQueue.main.async { [weak self] in
                self?.finishBroadcastWithError(NSError(
                    domain: "ZeehoScreenCast",
                    code: 1,
                    userInfo: [NSLocalizedDescriptionKey: "Screen broadcast stopped"]
                ))
            }
        }
        timer.resume()
        commandTimer = timer
    }

    private func stopCommandTimer() {
        commandTimer?.cancel()
        commandTimer = nil
    }

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        guard sampleBufferType == .video else { return }
        server.append(sampleBuffer)
    }
}

private final class ReplayCastServer {
    private let queue = DispatchQueue(label: "io.github.lswlc33.zeehocoui.broadcast", qos: .userInitiated)
    private let logger = Logger(subsystem: "io.github.lswlc33.zeehocoui.broadcast", category: "ReplayCast")
    private var listeners: [NWListener] = []
    private var connections: [NWConnection] = []
    private var config: CastWire.CaptureConfig?
    private var encoder: VTCompressionSession?
    private var latestFrame: Data?
    private var sentFirstFrame = false
    private var frameIndex: Int32 = 0
    private var paused = false
    private var started = false
    private var startReported = false
    private var listenersReady = 0

    func start(completion: @escaping (Error?) -> Void) {
        queue.async {
            do {
                let endpoints = [(CastWire.portControl, "control"), (CastWire.portMedia, "media"), (CastWire.portData, "data")]
                for (port, name) in endpoints {
                    let listener = try NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: UInt16(port))!)
                    listener.newConnectionHandler = { [weak self] connection in self?.accept(connection, channel: name) }
                    listener.stateUpdateHandler = { [weak self] state in
                        guard let self, !self.startReported else { return }
                        if case .ready = state {
                            self.listenersReady += 1
                            if self.listenersReady == endpoints.count {
                                self.startReported = true
                                self.logger.info("broadcast upload listeners ready on 10920/10921/10922")
                                completion(nil)
                            }
                        }
                        if case .failed = state {
                            self.startReported = true
                            self.stopLocked()
                            completion(NSError(domain: "ReplayCastListener", code: 1))
                        }
                    }
                    listener.start(queue: self.queue)
                    self.listeners.append(listener)
                }
            } catch {
                self.stopLocked()
                completion(error)
            }
        }
    }
    func setPaused(_ value: Bool) { queue.async { self.paused = value } }

    func append(_ sample: CMSampleBuffer) {
        queue.async {
            guard !self.paused, let image = CMSampleBufferGetImageBuffer(sample) else { return }
            
            guard let encoder = self.encoder, let config = self.config else { return }
            guard CVPixelBufferGetWidth(image) == config.width, CVPixelBufferGetHeight(image) == config.height else {
                self.logger.error("ReplayKit dimensions differ from negotiated encoder dimensions")
                return
            }
            let pts = CMSampleBufferGetPresentationTimeStamp(sample)
            VTCompressionSessionEncodeFrame(encoder, imageBuffer: image, presentationTimeStamp: pts, duration: .invalid, frameProperties: nil, sourceFrameRefcon: nil, infoFlagsOut: nil)
        }
    }

    private func createEncoder(config: CastWire.CaptureConfig) {
        guard config.encoder == Int32(CastWire.codecAVC) else { return }
        var session: VTCompressionSession?
        let status = VTCompressionSessionCreate(allocator: kCFAllocatorDefault, width: Int32(config.width), height: Int32(config.height), codecType: kCMVideoCodecType_H264, encoderSpecification: nil, imageBufferAttributes: nil, compressedDataAllocator: nil, outputCallback: replayCastOutput, refcon: Unmanaged.passUnretained(self).toOpaque(), compressionSessionOut: &session)
        guard status == noErr, let session else {
            logger.error("VideoToolbox H.264 session creation failed: \(status)")
            return
        }
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_ExpectedFrameRate, value: NSNumber(value: config.fps))
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_AverageBitRate, value: NSNumber(value: config.bitrate))
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_MaxKeyFrameIntervalDuration, value: NSNumber(value: 1))
        let prepared = VTCompressionSessionPrepareToEncodeFrames(session)
        guard prepared == noErr else {
            VTCompressionSessionInvalidate(session)
            logger.error("VideoToolbox prepare failed")
            return
        }
        self.encoder = session
    }

    private func accept(_ connection: NWConnection, channel: String) {
        ScreenCastShared.log("\(channel)-connected")
        connections.append(connection)
        connection.start(queue: queue)
        receive(connection, channel: channel, buffer: Data())
    }

    private func receive(_ connection: NWConnection, channel: String, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] chunk, _, complete, error in
            guard let self else { connection.cancel(); return }
            var bytes = buffer
            if let chunk { bytes.append(chunk) }
            if error != nil {
                ScreenCastShared.log("connection-failed")
                self.logger.error("broadcast client connection failed")
                connection.cancel()
                return
            }
            do {
                let consumed = try self.consume(bytes, connection: connection, channel: channel)
                bytes.removeFirst(consumed)
                if complete { connection.cancel(); return }
                self.receive(connection, channel: channel, buffer: bytes)
            } catch {
                ScreenCastShared.log("protocol-failed")
                self.logger.error("broadcast client sent an invalid protocol frame")
                connection.cancel()
            }
        }
    }

    private func consume(_ bytes: Data, connection: NWConnection, channel: String) throws -> Int {
        if channel == "control" {
            guard bytes.count >= CastWire.controlHeader else { return 0 }
            let count = Int(bytes.readI32LE(at: 4))
            guard count >= CastWire.controlMin, count <= CastWire.controlMax else { throw CastWire.CodecError.invalidControlLength(count) }
            guard bytes.count >= count else { return 0 }
            guard let request = try CastWire.decodeControlFrame(bytes) else { return count }
            switch request.type {
            case CastWire.msgPing, CastWire.msgAck, CastWire.msgInfoA, CastWire.msgInfoB, CastWire.msgQuerySpeed:
                try send(CastWire.ControlFrame(type: request.type + 1, code: request.code), on: connection)
                if request.type == CastWire.msgInfoB {
                    try send(CastWire.ControlFrame(type: CastWire.msgMirrorControl, body: Data("{\"control\":1}".utf8)), on: connection)
                }
            case CastWire.msgClientInfoRequest, CastWire.msgSerialCheck:
                // These replies require HUID/key material or a verified vehicle serial. No fabricated identity/authorization.
                logger.error("control request requires pairing data; request left unanswered")
                return count
            case CastWire.msgStartSignal:
                logger.info("vehicle start signal received")
            default: break
            }
            return count
        }
        guard bytes.count >= CastWire.mediaHeader else { return 0 }
        let bodyLength = Int(bytes.readU16LE(at: 2))
        let count = CastWire.mediaHeader + bodyLength
        guard bytes.count >= count else { return 0 }
        guard let request = try CastWire.decodeMediaFrame(bytes) else { return count }
        if channel == "media" {
            try handleMedia(request, connection: connection)
            return count
        }
        guard request.command == CastWire.cmdPullFrame else { return count }
        if let frame = latestFrame, started {
            let payload = CastWire.encodeFramePacket(frame, index: frameIndex, extended: config?.extended == true)
            if config?.extended == true { frameIndex &+= 1 }
            if !sentFirstFrame {
                sentFirstFrame = true
                let byteCount = payload.count
                connection.send(content: payload, completion: .contentProcessed { error in
                    ScreenCastShared.log(error == nil ? "first-frame-sent" : "connection-failed", count: byteCount)
                })
            } else {
                connection.send(content: payload, completion: .contentProcessed { _ in })
            }
        } else {
            connection.send(content: Data([0, 0, 0, 0]), completion: .contentProcessed { _ in })
        }
        return count
    }

    private func handleMedia(_ request: CastWire.MediaFrame, connection: NWConnection) throws {
        switch request.command {
        case CastWire.cmdConfigure:
            let next = try CastWire.CaptureConfig.parse(request.body)
            guard next.encoder == Int32(CastWire.codecAVC), next.fps > 0, next.bitrate > 0 else { throw NSError(domain: "ReplayCastConfiguration", code: 1) }
            if let encoder { VTCompressionSessionInvalidate(encoder); self.encoder = nil }
            latestFrame = nil
            sentFirstFrame = false
            started = false
            frameIndex = 0
            config = next
            createEncoder(config: next)
            guard encoder != nil else { throw NSError(domain: "ReplayCastConfiguration", code: 2) }
            ScreenCastShared.log("encoder-ready", count: Int(next.fps))
            logger.info("media configuration accepted by VideoToolbox")
            let response = CastWire.CaptureConfig.encoderReply(codec: Int32(CastWire.codecAVC), width: next.width, height: next.height, extendedAck: next.extended)
            try send(CastWire.MediaFrame(command: CastWire.cmdConfigureAck, serial: request.serial, body: response).encoded(), on: connection)
        case CastWire.cmdHeartbeatA:
            try send(CastWire.MediaFrame(command: CastWire.cmdHeartbeatAReply, serial: request.serial, body: CastWire.heartbeatReply).encoded(), on: connection)
        case CastWire.cmdHeartbeatB:
            try send(CastWire.MediaFrame(command: CastWire.cmdHeartbeatBReply, serial: request.serial).encoded(), on: connection)
        case CastWire.cmdViewConfig:
            try send(CastWire.MediaFrame(command: CastWire.cmdViewConfigReply, serial: request.serial, body: Data(CastWire.viewConfigReplyJSON.utf8)).encoded(), on: connection)
        case CastWire.cmdStart:
            guard config != nil, encoder != nil else {
                logger.error("start rejected: no matching ReplayKit frame has initialized the encoder")
                throw NSError(domain: "ReplayCastConfiguration", code: 3)
            }
            started = true
            logger.info("media start accepted; frame pull is active")
            try send(CastWire.MediaFrame(command: CastWire.cmdStartAck, serial: request.serial).encoded(), on: connection)
        default: break
        }
    }

    private func send(_ frame: CastWire.ControlFrame, on connection: NWConnection) throws { try send(frame.encoded(), on: connection) }
    private func send(_ data: Data, on connection: NWConnection) throws { connection.send(content: data, completion: .contentProcessed { _ in }) }

    fileprivate func encodedFrame(_ sample: CMSampleBuffer) {
        queue.async { [weak self] in
            guard let self, self.started else { return }
            guard CMSampleBufferDataIsReady(sample) else { return }
            guard let block = CMSampleBufferGetDataBuffer(sample) else { return }
            var total = 0
            var lengthAtOffset = 0
            var pointer: UnsafeMutablePointer<Int8>?
            let status = CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: &lengthAtOffset, totalLengthOut: &total, dataPointerOut: &pointer)
            guard status == noErr, let pointer else { return }
            var output = Data()
            let bytes = UnsafeRawBufferPointer(start: pointer, count: total)
            var offset = 0
            while offset + 4 <= total {
                let b0 = UInt32(bytes[offset])
                let b1 = UInt32(bytes[offset + 1])
                let b2 = UInt32(bytes[offset + 2])
                let b3 = UInt32(bytes[offset + 3])
                let length = Int((b0 << 24) | (b1 << 16) | (b2 << 8) | b3)
                offset += 4
                guard offset + length <= total else { return }
                output.append(contentsOf: [0, 0, 0, 1])
                output.append(contentsOf: bytes[offset..<(offset + length)])
                offset += length
            }
            guard !output.isEmpty else { return }
            if let description = CMSampleBufferGetFormatDescription(sample), CMFormatDescriptionGetMediaSubType(description) == kCMVideoCodecType_H264 {
                let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false) as? [[CFString: Any]]
                if attachments?.first?[kCMSampleAttachmentKey_NotSync] as? Bool != true {
                    output = self.parameterSetsData(description) + output
                }
            }
            if self.latestFrame == nil { ScreenCastShared.log("first-frame", count: output.count) }
            self.latestFrame = output
        }
    }

    private func parameterSetsData(_ description: CMFormatDescription) -> Data {
        var output = Data()
        for index in 0..<2 {
            var pointer: UnsafePointer<UInt8>?
            var size = 0
            var count = 0
            var header: Int32 = 0
            guard CMVideoFormatDescriptionGetH264ParameterSetAtIndex(description, parameterSetIndex: index, parameterSetPointerOut: &pointer, parameterSetSizeOut: &size, parameterSetCountOut: &count, nalUnitHeaderLengthOut: &header) == noErr, let pointer else { continue }
            output.append(contentsOf: [0, 0, 0, 1])
            output.append(UnsafeBufferPointer(start: pointer, count: size))
        }
        return output
    }

    private func stopLocked() {
        listeners.forEach { $0.cancel() }
        listeners.removeAll()
        connections.forEach { $0.cancel() }
        connections.removeAll()
        if let encoder { VTCompressionSessionInvalidate(encoder); self.encoder = nil }
        config = nil
        latestFrame = nil
        started = false
        startReported = false
        listenersReady = 0
    }

    func stop() { queue.async { self.stopLocked() } }
}

private let replayCastOutput: VTCompressionOutputCallback = { refcon, _, status, _, sampleBuffer in
    guard status == noErr, let sampleBuffer, let refcon else { return }
    Unmanaged<ReplayCastServer>.fromOpaque(refcon).takeUnretainedValue().encodedFrame(sampleBuffer)
}

private extension Data {
    func readI32LE(at offset: Int) -> Int32 {
        Int32(bitPattern: UInt32(self[offset]) | UInt32(self[offset + 1]) << 8 | UInt32(self[offset + 2]) << 16 | UInt32(self[offset + 3]) << 24)
    }
    func readU16LE(at offset: Int) -> UInt16 { UInt16(self[offset]) | UInt16(self[offset + 1]) << 8 }
}
