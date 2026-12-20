// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Lobo iPhone: ponte nativa do Flutter.
// - Configurações salvas (UserDefaults), bateria e gateway do Wi-Fi.
// - Áudio de conversa: AVAudioSession playAndRecord/voiceChat com
//   Bluetooth HFP (capacete), captura e reprodução PCM16 16 kHz mono
//   em quadros de 20 ms (320 amostras). Modo de fundo "audio" no
//   Info.plist para a conversa continuar com a tela apagada.

import AVFoundation
import Darwin
import Flutter
import UIKit

final class MatilhaNative: NSObject, FlutterStreamHandler {
  private var captureSink: FlutterEventSink?
  private let engine = AVAudioEngine()
  private let player = AVAudioPlayerNode()
  private var playerAttached = false
  private var captureBuffer = Data()
  private let frameBytes = 640 // 320 amostras PCM16
  private var audioRunning = false
  private var musicOption = "duck"

  private lazy var pcmFormat: AVAudioFormat = {
    AVAudioFormat(
      commonFormat: .pcmFormatInt16,
      sampleRate: 16000,
      channels: 1,
      interleaved: true)!
  }()

  func register(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(name: "matilha/native", binaryMessenger: messenger)
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else { result(nil); return }
      switch call.method {
      case "loadSettings":
        let defaults = UserDefaults.standard
        var map: [String: String] = [:]
        for (key, value) in defaults.dictionaryRepresentation()
        where key.hasPrefix("matilha.") {
          if let text = value as? String {
            map[String(key.dropFirst("matilha.".count))] = text
          }
        }
        result(map)
      case "saveSettings":
        if let values = call.arguments as? [String: String] {
          let defaults = UserDefaults.standard
          for (key, value) in values {
            defaults.set(value, forKey: "matilha.\(key)")
          }
        }
        result(nil)
      case "batteryPercent":
        UIDevice.current.isBatteryMonitoringEnabled = true
        let level = UIDevice.current.batteryLevel
        result(level < 0 ? -1 : Int((level * 100).rounded()))
      case "gatewayAddress":
        result(self.gatewayCandidate())
      case "requestMicrophone":
        AVAudioSession.sharedInstance().requestRecordPermission { granted in
          DispatchQueue.main.async { result(granted) }
        }
      case "startAudio":
        if let args = call.arguments as? [String: Any],
           let option = args["musicOption"] as? String {
          self.musicOption = option
        }
        result(self.startAudio())
      case "stopAudio":
        self.stopAudio()
        result(nil)
      case "playFrame":
        if let data = call.arguments as? FlutterStandardTypedData {
          self.playFrame(data.data)
        }
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }

    let captureChannel = FlutterEventChannel(
      name: "matilha/capture", binaryMessenger: messenger)
    captureChannel.setStreamHandler(self)

    NotificationCenter.default.addObserver(
      self,
      selector: #selector(handleInterruption),
      name: AVAudioSession.interruptionNotification,
      object: nil)
    NotificationCenter.default.addObserver(
      self,
      selector: #selector(handleRouteChange),
      name: AVAudioSession.routeChangeNotification,
      object: nil)
  }

  func onListen(
    withArguments arguments: Any?,
    eventSink events: @escaping FlutterEventSink
  ) -> FlutterError? {
    captureSink = events
    return nil
  }

  func onCancel(withArguments arguments: Any?) -> FlutterError? {
    captureSink = nil
    return nil
  }

// MARK: - Gateway

/// O iOS não expõe o gateway em API pública. O alfa é o dono do
/// hotspot, então o endereço dele é o ".1" da rede Wi-Fi do iPhone
/// (ex.: iPhone 192.168.43.55 -> alfa 192.168.43.1). Se não der,
/// o aplicativo tem o campo de IP manual como reserva.
private func gatewayCandidate() -> String? {
  var address: String?
  var ifaddr: UnsafeMutablePointer<ifaddrs>?
  guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return nil }
  defer { freeifaddrs(ifaddr) }
  var pointer: UnsafeMutablePointer<ifaddrs>? = first
  while let current = pointer {
    let interface = current.pointee
    if interface.ifa_addr.pointee.sa_family == UInt8(AF_INET) {
      let name = String(cString: interface.ifa_name)
      if name == "en0" {
        var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
        getnameinfo(
          interface.ifa_addr,
          socklen_t(interface.ifa_addr.pointee.sa_len),
          &hostname,
          socklen_t(hostname.count),
          nil,
          0,
          NI_NUMERICHOST)
        address = String(cString: hostname)
      }
    }
    pointer = interface.ifa_next
  }
  guard let ip = address else { return nil }
  let parts = ip.split(separator: ".")
  guard parts.count == 4 else { return nil }
  return "\(parts[0]).\(parts[1]).\(parts[2]).1"
}

// MARK: - Áudio

private func configureSession() -> Bool {
  let session = AVAudioSession.sharedInstance()
  do {
    var options: AVAudioSession.CategoryOptions = [
      .allowBluetoothHFP,
    ]
    if musicOption == "duck" {
      options.insert(.duckOthers)
    }
    // "pause" e "nothing": sem duckOthers; a sessão de conversa
    // assume o áudio enquanto a matilha estiver aberta.
    try session.setCategory(.playAndRecord, mode: .voiceChat, options: options)
    try session.setPreferredSampleRate(16000)
    try session.setPreferredIOBufferDuration(0.02)
    try session.setActive(true, options: [])
    return true
  } catch {
    return false
  }
}

private func startAudio() -> Bool {
  if audioRunning { return true }
  guard configureSession() else { return false }

  if !playerAttached {
    engine.attach(player)
    engine.connect(player, to: engine.mainMixerNode, format: pcmFormat)
    playerAttached = true
  }

  let input = engine.inputNode
  let inputFormat = input.outputFormat(forBus: 0)
  guard let converter = AVAudioConverter(from: inputFormat, to: pcmFormat)
  else { return false }

  captureBuffer.removeAll()
  input.removeTap(onBus: 0)
  input.installTap(onBus: 0, bufferSize: 1024, format: inputFormat) {
    [weak self] buffer, _ in
    guard let self = self else { return }
    let ratio = 16000.0 / inputFormat.sampleRate
    let capacity = AVAudioFrameCount(Double(buffer.frameLength) * ratio) + 64
    guard let converted = AVAudioPCMBuffer(
      pcmFormat: self.pcmFormat, frameCapacity: capacity)
    else { return }
    var error: NSError?
    var fed = false
    converter.convert(to: converted, error: &error) { _, status in
      if fed {
        status.pointee = .noDataNow
        return nil
      }
      fed = true
      status.pointee = .haveData
      return buffer
    }
    if error != nil || converted.frameLength == 0 { return }
    guard let channel = converted.int16ChannelData?[0] else { return }
    let byteCount = Int(converted.frameLength) * 2
    self.captureBuffer.append(
      Data(bytes: channel, count: byteCount))
    while self.captureBuffer.count >= self.frameBytes {
      let frame = self.captureBuffer.prefix(self.frameBytes)
      self.captureBuffer.removeFirst(self.frameBytes)
      let sink = self.captureSink
      DispatchQueue.main.async {
        sink?(FlutterStandardTypedData(bytes: Data(frame)))
      }
    }
  }

  engine.prepare()
  do {
    try engine.start()
  } catch {
    input.removeTap(onBus: 0)
    return false
  }
  player.play()
  audioRunning = true
  return true
}

private func stopAudio() {
  guard audioRunning else { return }
  audioRunning = false
  engine.inputNode.removeTap(onBus: 0)
  player.stop()
  engine.stop()
  captureBuffer.removeAll()
  try? AVAudioSession.sharedInstance().setActive(
    false, options: [.notifyOthersOnDeactivation])
}

private func playFrame(_ data: Data) {
  guard audioRunning, data.count >= frameBytes else { return }
  guard let buffer = AVAudioPCMBuffer(
    pcmFormat: pcmFormat, frameCapacity: 320)
  else { return }
  buffer.frameLength = 320
  guard let channel = buffer.int16ChannelData?[0] else { return }
  data.withUnsafeBytes { raw in
    if let base = raw.baseAddress {
      memcpy(channel, base, frameBytes)
    }
  }
  if !player.isPlaying { player.play() }
  player.scheduleBuffer(buffer, completionHandler: nil)
}

@objc private func handleInterruption(_ notification: Notification) {
  guard let info = notification.userInfo,
        let typeValue = info[AVAudioSessionInterruptionTypeKey] as? UInt,
        let type = AVAudioSession.InterruptionType(rawValue: typeValue)
  else { return }
  if type == .ended && audioRunning {
    _ = configureSession()
    if !engine.isRunning {
      try? engine.start()
    }
    player.play()
  }
}

@objc private func handleRouteChange(_ notification: Notification) {
  // Capacete conectou/desconectou no meio da conversa: a sessão de
  // conversa do iOS troca a rota sozinha; só garantimos o player ativo.
  if audioRunning && !player.isPlaying {
    player.play()
  }
}
}
