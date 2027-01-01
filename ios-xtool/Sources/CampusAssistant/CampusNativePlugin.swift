import Foundation
import Capacitor
import Security
import UIKit
import AVFoundation
import CoreBluetooth
import Network
import SafariServices

/// 供 React 层通过 `registerPlugin('CampusNative')` 调用的原生能力：
/// 安全存储（Keychain）、原生 HTTP（不受 CORS 限制）、扫码、蓝牙搜索、易校园本机回调服务、
/// 打开外链、读取版本号、保持亮屏。
@objc(CampusNativePlugin)
public class CampusNativePlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "CampusNativePlugin"
    public let jsName = "CampusNative"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "secureGet", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "secureSet", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "secureDelete", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "httpRequest", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "scanQr", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "bleScan", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "qrLogin", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "cancelQrLogin", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openExternal", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "appInfo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "keepAwake", returnType: CAPPluginReturnPromise)
    ]

    private let keychainService = "com.campus.assistant.secure"

    // 扫码页 / 蓝牙 / 本地回调服务的强引用
    private var scannerVC: QrScannerViewController?
    private var bleCentral: CBCentralManager?
    private var bleDelegate: BleScannerDelegate?
    private var bleTimer: Timer?
    private var bleDevices: [[String: Any]] = []
    private var bleCall: CAPPluginCall?
    private var qrListener: NWListener?
    private var qrCall: CAPPluginCall?
    private var qrToken: String = ""
    private var qrBgTask: UIBackgroundTaskIdentifier = .invalid

    public override func load() {
        NotificationCenter.default.addObserver(
            self, selector: #selector(onAppDidEnterBackground),
            name: UIApplication.didEnterBackgroundNotification, object: nil)
        NotificationCenter.default.addObserver(
            self, selector: #selector(onAppWillEnterForeground),
            name: UIApplication.willEnterForegroundNotification, object: nil)
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
    }

    @objc private func onAppDidEnterBackground() {
        // 用户切到易校园 App 扫码授权期间，申请一小段后台时间让本机回调服务保持存活。
        guard qrCall != nil, qrBgTask == .invalid else { return }
        qrBgTask = UIApplication.shared.beginBackgroundTask(withName: "qzxy-qr-callback") { [weak self] in
            self?.endQrBackgroundTask()
        }
    }

    @objc private func onAppWillEnterForeground() {
        endQrBackgroundTask()
    }

    private func endQrBackgroundTask() {
        guard qrBgTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(qrBgTask)
        qrBgTask = .invalid
    }

    // MARK: - Keychain

    private func keychainQuery(_ key: String) -> [String: Any] {
        return [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: key
        ]
    }

    @objc func secureGet(_ call: CAPPluginCall) {
        guard let key = call.getString("key"), !key.isEmpty else {
            call.reject("缺少 key")
            return
        }
        var query = keychainQuery(key)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecSuccess, let data = item as? Data, let value = String(data: data, encoding: .utf8) {
            call.resolve(["value": value])
        } else if status == errSecItemNotFound || status == errSecSuccess {
            call.resolve(["value": NSNull()])
        } else {
            call.reject("读取安全存储失败（\(status)）")
        }
    }

    @objc func secureSet(_ call: CAPPluginCall) {
        guard let key = call.getString("key"), !key.isEmpty, let value = call.getString("value") else {
            call.reject("缺少 key 或 value")
            return
        }
        let query = keychainQuery(key)
        SecItemDelete(query as CFDictionary)
        var add = query
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(add as CFDictionary, nil)
        if status == errSecSuccess {
            call.resolve()
        } else {
            call.reject("写入安全存储失败（\(status)）")
        }
    }

    @objc func secureDelete(_ call: CAPPluginCall) {
        guard let key = call.getString("key"), !key.isEmpty else {
            call.reject("缺少 key")
            return
        }
        let status = SecItemDelete(keychainQuery(key) as CFDictionary)
        if status == errSecSuccess || status == errSecItemNotFound {
            call.resolve()
        } else {
            call.reject("删除安全存储失败（\(status)）")
        }
    }

    // MARK: - HTTP

    @objc func httpRequest(_ call: CAPPluginCall) {
        guard let urlString = call.getString("url"), let url = URL(string: urlString) else {
            call.reject("无效的请求地址")
            return
        }
        let method = (call.getString("method") ?? "GET").uppercased()
        var headers: [String: String] = [:]
        if let raw = call.getObject("headers") {
            for (k, v) in raw {
                if let s = v as? String { headers[k] = s } else { headers[k] = "\(v)" }
            }
        }
        let timeoutMs = call.getInt("timeoutMs") ?? 15000
        let follow = call.getBool("followRedirects") ?? true
        let timeout = max(1.0, Double(timeoutMs) / 1000.0)

        let config = URLSessionConfiguration.ephemeral
        let cookieStorage = HTTPCookieStorage()
        config.httpCookieStorage = cookieStorage
        // 发请求时不自动注入存储里的 Cookie（由 JS 手工 Cookie 罐控制，保证账号隔离），
        // 但仍把响应的 Set-Cookie 写入 cookieStorage，以便可靠抓取 JSESSIONID。
        config.httpShouldSetCookies = false
        config.httpCookieAcceptPolicy = .always
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCache = nil
        config.timeoutIntervalForRequest = timeout
        config.timeoutIntervalForResource = timeout

        let delegate = HttpTaskDelegate(followRedirects: follow)
        let session = URLSession(configuration: config, delegate: delegate, delegateQueue: nil)
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = timeout
        for (k, v) in headers {
            request.setValue(v, forHTTPHeaderField: k)
        }
        if let bodyBase64 = call.getString("bodyBase64"), let data = Data(base64Encoded: bodyBase64) {
            request.httpBody = data
        } else if let bodyText = call.getString("body") {
            request.httpBody = bodyText.data(using: .utf8)
        }

        let task = session.dataTask(with: request) { data, response, error in
            defer { session.finishTasksAndInvalidate() }
            if let error = error {
                let ns = error as NSError
                let timedOut = ns.code == NSURLErrorTimedOut
                call.resolve([
                    "status": 0,
                    "finalUrl": url.absoluteString,
                    "headers": [String: String](),
                    "setCookies": [String](),
                    "bodyBase64": "",
                    "networkError": ns.localizedDescription,
                    "timedOut": timedOut
                ])
                return
            }
            guard let http = response as? HTTPURLResponse else {
                call.resolve([
                    "status": 0,
                    "finalUrl": url.absoluteString,
                    "headers": [String: String](),
                    "setCookies": [String](),
                    "bodyBase64": "",
                    "networkError": "未收到 HTTP 响应",
                    "timedOut": false
                ])
                return
            }
            var headersOut: [String: String] = [:]
            var rawHeaders: [String: String] = [:]
            for (k, v) in http.allHeaderFields {
                let key = "\(k)".lowercased()
                let val = "\(v)"
                headersOut[key] = val
                rawHeaders["\(k)"] = val
            }
            // 抓 Cookie 双通道：
            // ① 从本轮会话私有 cookieStorage 兜底（URLSession 在部分 iOS 版本会把 Set-Cookie
            //    从 allHeaderFields 剥离，但会写入 cookieStorage，故优先用它保证 JSESSIONID 不丢）；
            // ② 再从 allHeaderFields 解析补充。
            var setCookieMap: [String: String] = [:]
            if let u = http.url, let stored = cookieStorage.cookies(for: u) {
                for c in stored { setCookieMap[c.name] = c.value }
            }
            for c in HTTPCookie.cookies(withResponseHeaderFields: rawHeaders, for: http.url ?? url) {
                setCookieMap[c.name] = c.value
            }
            let setCookies = setCookieMap.map { "\($0.key)=\($0.value)" }
            call.resolve([
                "status": http.statusCode,
                "finalUrl": http.url?.absoluteString ?? url.absoluteString,
                "headers": headersOut,
                "setCookies": setCookies,
                "bodyBase64": (data ?? Data()).base64EncodedString()
            ])
        }
        task.resume()
    }

    // MARK: - 扫码

    @objc func scanQr(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self = self else {
                call.reject("应用状态异常，请重试")
                return
            }
            switch AVCaptureDevice.authorizationStatus(for: .video) {
            case .authorized:
                self.presentScanner(call)
            case .notDetermined:
                AVCaptureDevice.requestAccess(for: .video) { granted in
                    DispatchQueue.main.async {
                        if granted {
                            self.presentScanner(call)
                        } else {
                            call.reject("未获得相机权限，请在系统设置中允许访问相机")
                        }
                    }
                }
            default:
                call.reject("未获得相机权限，请在系统设置中允许访问相机")
            }
        }
    }

    private func presentScanner(_ call: CAPPluginCall) {
        guard let top = topViewController() else {
            call.reject("无法打开扫码页面")
            return
        }
        if scannerVC != nil {
            call.reject("扫码页面已打开")
            return
        }
        let vc = QrScannerViewController()
        vc.modalPresentationStyle = .fullScreen
        vc.onResult = { [weak self, weak vc] text in
            vc?.dismiss(animated: true) {
                self?.scannerVC = nil
                if let text = text, !text.isEmpty {
                    call.resolve(["text": text])
                } else {
                    call.resolve(["text": NSNull()])
                }
            }
        }
        scannerVC = vc
        top.present(vc, animated: true)
    }

    private func topViewController() -> UIViewController? {
        var top = bridge?.viewController
        while let presented = top?.presentedViewController {
            top = presented
        }
        return top
    }

    // MARK: - 蓝牙搜索

    @objc func bleScan(_ call: CAPPluginCall) {
        let durationMs = max(1000, min(call.getInt("durationMs") ?? 8000, 20000))
        DispatchQueue.main.async { [weak self] in
            guard let self = self else {
                call.reject("应用状态异常，请重试")
                return
            }
            if self.bleCall != nil {
                call.reject("蓝牙搜索已在进行中")
                return
            }
            self.bleCall = call
            self.bleDevices = []
            self.bleDelegate = nil
            self.bleCentral?.stopScan()
            self.bleCentral = nil

            let delegate = BleScannerDelegate(
                onDevice: { [weak self] device in
                    guard let self = self, self.bleCall != nil else { return }
                    if !self.bleDevices.contains(where: { ($0["id"] as? String) == (device["id"] as? String) }) {
                        self.bleDevices.append(device)
                    }
                },
                onState: { [weak self] state, message in
                    guard let self = self, self.bleCall != nil else { return }
                    if let message = message {
                        self.finishBle(error: message)
                    } else if state == .poweredOn {
                        self.bleCentral?.scanForPeripherals(
                            withServices: nil,
                            options: [CBCentralManagerScanOptionAllowDuplicatesKey: false]
                        )
                        self.bleTimer?.invalidate()
                        self.bleTimer = Timer.scheduledTimer(withTimeInterval: Double(durationMs) / 1000.0, repeats: false) { _ in
                            self.finishBle(error: nil)
                        }
                    }
                }
            )
            self.bleDelegate = delegate
            self.bleCentral = CBCentralManager(
                delegate: delegate,
                queue: .main,
                options: [CBCentralManagerOptionShowPowerAlertKey: true]
            )
        }
    }

    private func finishBle(error: String?) {
        bleCentral?.stopScan()
        bleCentral = nil
        bleDelegate = nil
        bleTimer?.invalidate()
        bleTimer = nil
        guard let call = bleCall else { return }
        bleCall = nil
        var result: [String: Any] = ["devices": bleDevices]
        if let error = error {
            result["error"] = error
        }
        call.resolve(result)
    }

    // MARK: - 易校园扫码登录（本机回调）

    @objc func qrLogin(_ call: CAPPluginCall) {
        guard call.getString("authorizeUrl") != nil,
              let token = call.getString("token"), !token.isEmpty,
              let port = call.getInt("port"), port > 0, port <= 65535,
              let nwPort = NWEndpoint.Port(rawValue: UInt16(port)) else {
            call.reject("扫码授权参数不完整")
            return
        }
        stopQrListener()
        if qrCall != nil {
            qrCall?.reject("已取消")
            qrCall = nil
        }
        qrCall = call
        qrToken = token
        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            let listener = try NWListener(using: params, on: nwPort)
            listener.newConnectionHandler = { [weak self] connection in
                self?.handleQrConnection(connection)
            }
            listener.stateUpdateHandler = { [weak self] state in
                switch state {
                case .ready:
                    // 二维码由 React 层绘制，用户用易校园 App 扫码打开授权页；
                    // 这里只保持本机回调服务监听，等待易校园授权后跳回 127.0.0.1。
                    NSLog("CampusNative qrLogin listener ready on port \(port)")
                case .failed(let error):
                    self?.failQr("本机回调服务启动失败：\(error.localizedDescription)")
                default:
                    break
                }
            }
            listener.start(queue: .main)
            qrListener = listener
        } catch {
            failQr("无法监听本机端口 \(port)，请重试")
        }
    }

    private func handleQrConnection(_ connection: NWConnection) {
        connection.start(queue: .main)
        connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, _, _ in
            guard let self = self else {
                connection.cancel()
                return
            }
            let requestText = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
            let firstLine = requestText.components(separatedBy: "\r\n").first ?? ""
            let parts = firstLine.components(separatedBy: " ")
            let target = parts.count >= 2 ? parts[1] : ""
            let comps = URLComponents(string: "http://127.0.0.1" + target)
            let path = comps?.path ?? ""
            let items = comps?.queryItems ?? []
            let lastSegment = path.components(separatedBy: "/").last ?? ""
            let stateValue = items.first(where: { $0.name == "state" })?.value ?? ""
            let tokenOK = (lastSegment == self.qrToken) || (stateValue == self.qrToken)
            // 易校园回调携带 ymCode（与安卓端一致：优先 ymCode，缺失时回退 code）
            let ymCode = (items.first(where: { $0.name == "ymCode" })?.value ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let plainCode = (items.first(where: { $0.name == "code" })?.value ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let code = ymCode.isEmpty ? plainCode : ymCode

            if !tokenOK {
                let resp = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                connection.send(content: resp.data(using: .utf8), completion: .contentProcessed { _ in connection.cancel() })
                return
            }
            let ok = !code.isEmpty
            let body: String
            if ok {
                body = "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>授权完成</title></head><body style='font-family:-apple-system,PingFang SC,sans-serif;padding:36px;line-height:1.7'><h2>授权完成</h2><p>请返回“湖师大文理助手”继续操作。</p></body></html>"
            } else {
                body = "<!doctype html><html><head><meta charset='utf-8'><title>参数不完整</title></head><body style='font-family:-apple-system,PingFang SC,sans-serif;padding:36px;line-height:1.7'><h2>授权参数不完整</h2><p>请返回应用刷新二维码后重试。</p></body></html>"
            }
            let length = body.utf8.count
            let resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: \(length)\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n" + body
            connection.send(content: resp.data(using: .utf8), completion: .contentProcessed { _ in connection.cancel() })

            if ok, self.qrCall != nil {
                let authTypeRaw = items.first(where: { $0.name == "authType" })?.value ?? ""
                let authType = authTypeRaw.isEmpty ? "2" : authTypeRaw
                let platform = items.first(where: { $0.name == "platform" })?.value ?? ""
                let schoolCode = items.first(where: { $0.name == "schoolCode" })?.value ?? ""
                self.finishQr(code: code, authType: authType, platform: platform, schoolCode: schoolCode)
            }
        }
    }

    private func finishQr(code: String, authType: String, platform: String, schoolCode: String) {
        stopQrListener()
        guard let call = qrCall else { return }
        qrCall = nil
        call.resolve([
            "code": code,
            "authType": authType,
            "platform": platform,
            "schoolCode": schoolCode
        ])
    }

    private func failQr(_ message: String) {
        stopQrListener()
        guard let call = qrCall else { return }
        qrCall = nil
        call.reject(message)
    }

    private func stopQrListener() {
        qrListener?.stateUpdateHandler = nil
        qrListener?.newConnectionHandler = nil
        qrListener?.cancel()
        qrListener = nil
        endQrBackgroundTask()
    }

    @objc func cancelQrLogin(_ call: CAPPluginCall) {
        stopQrListener()
        if let pending = qrCall {
            pending.reject("已取消")
            qrCall = nil
        }
        call.resolve()
    }

    // MARK: - 其他

    @objc func openExternal(_ call: CAPPluginCall) {
        guard let urlString = call.getString("url"), let url = URL(string: urlString) else {
            call.reject("无效的链接")
            return
        }
        DispatchQueue.main.async {
            UIApplication.shared.open(url, options: [:]) { ok in
                call.resolve(["opened": ok])
            }
        }
    }

    @objc func appInfo(_ call: CAPPluginCall) {
        let info = Bundle.main.infoDictionary
        let version = (info?["CFBundleShortVersionString"] as? String) ?? "0"
        let build = (info?["CFBundleVersion"] as? String) ?? "0"
        call.resolve(["version": version, "build": build, "platform": "ios"])
    }

    @objc func keepAwake(_ call: CAPPluginCall) {
        let enabled = call.getBool("enabled") ?? false
        DispatchQueue.main.async {
            UIApplication.shared.isIdleTimerDisabled = enabled
        }
        call.resolve()
    }
}

// MARK: - HTTP 重定向控制

final class HttpTaskDelegate: NSObject, URLSessionTaskDelegate {
    private let followRedirects: Bool

    init(followRedirects: Bool) {
        self.followRedirects = followRedirects
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        completionHandler(followRedirects ? request : nil)
    }
}

// MARK: - 蓝牙扫描委托

final class BleScannerDelegate: NSObject, CBCentralManagerDelegate {
    private let onDevice: ([String: Any]) -> Void
    private let onState: (CBManagerState, String?) -> Void

    init(onDevice: @escaping ([String: Any]) -> Void, onState: @escaping (CBManagerState, String?) -> Void) {
        self.onDevice = onDevice
        self.onState = onState
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            onState(.poweredOn, nil)
        case .poweredOff:
            onState(.poweredOff, "蓝牙未开启，请打开蓝牙后重试")
        case .unauthorized:
            onState(.unauthorized, "未获得蓝牙权限，请在系统设置中允许访问蓝牙")
        case .unsupported:
            onState(.unsupported, "此设备不支持蓝牙")
        default:
            break
        }
    }

    func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        var name = peripheral.name ?? ""
        if name.isEmpty, let local = advertisementData[CBAdvertisementDataLocalNameKey] as? String {
            name = local
        }
        if name.isEmpty { return }
        var manufacturerHex = ""
        if let mfr = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
            manufacturerHex = mfr.map { String(format: "%02X", $0) }.joined()
        }
        var serviceDataHex = ""
        if let sdMap = advertisementData[CBAdvertisementDataServiceDataKey] as? [CBUUID: Data], let first = sdMap.first {
            serviceDataHex = first.value.map { String(format: "%02X", $0) }.joined()
        }
        onDevice([
            "id": peripheral.identifier.uuidString,
            "name": name,
            "rssi": RSSI.intValue,
            "manufacturerData": manufacturerHex,
            "serviceData": serviceDataHex
        ])
    }
}

// MARK: - 二维码扫码页

final class QrScannerViewController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var onResult: ((String?) -> Void)?

    private let session = AVCaptureSession()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var handled = false
    private var hintLabel: UILabel?
    private var cameraFailureText: String?

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        setupCamera()
        setupOverlay()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        if session.isRunning {
            DispatchQueue.global(qos: .userInitiated).async { [session] in
                session.stopRunning()
            }
        }
    }

    private func setupCamera() {
        guard let device = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: device),
              session.canAddInput(input) else {
            cameraFailureText = "无法使用相机，请检查相机权限"
            return
        }
        session.addInput(input)
        let output = AVCaptureMetadataOutput()
        guard session.canAddOutput(output) else {
            cameraFailureText = "无法启动扫码，请稍后重试"
            return
        }
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        if output.availableMetadataObjectTypes.contains(.qr) {
            output.metadataObjectTypes = [.qr]
        }
        let preview = AVCaptureVideoPreviewLayer(session: session)
        preview.videoGravity = .resizeAspectFill
        preview.frame = view.bounds
        view.layer.addSublayer(preview)
        previewLayer = preview
        DispatchQueue.global(qos: .userInitiated).async { [session] in
            session.startRunning()
        }
    }

    private func setupOverlay() {
        let label = UILabel()
        label.text = cameraFailureText ?? "将设备二维码放入取景框内"
        label.textColor = .white
        label.font = UIFont.systemFont(ofSize: 15, weight: .medium)
        label.textAlignment = .center
        label.numberOfLines = 0
        label.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(label)
        hintLabel = label

        let button = UIButton(type: .system)
        button.setTitle("取消", for: .normal)
        button.setTitleColor(.white, for: .normal)
        button.titleLabel?.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        button.backgroundColor = UIColor.white.withAlphaComponent(0.22)
        button.layer.cornerRadius = 22
        button.translatesAutoresizingMaskIntoConstraints = false
        button.addTarget(self, action: #selector(cancelTapped), for: .touchUpInside)
        view.addSubview(button)

        NSLayoutConstraint.activate([
            label.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 24),
            label.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -24),
            label.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 28),
            button.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            button.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -28),
            button.widthAnchor.constraint(equalToConstant: 96),
            button.heightAnchor.constraint(equalToConstant: 44)
        ])
    }

    @objc private func cancelTapped() {
        finish(nil)
    }

    private func finish(_ text: String?) {
        if handled { return }
        handled = true
        if session.isRunning {
            DispatchQueue.global(qos: .userInitiated).async { [session] in
                session.stopRunning()
            }
        }
        let cb = onResult
        onResult = nil
        DispatchQueue.main.async {
            cb?(text)
        }
    }

    func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard !handled else { return }
        for object in metadataObjects {
            if let code = object as? AVMetadataMachineReadableCodeObject,
               code.type == .qr,
               let value = code.stringValue,
               !value.isEmpty {
                finish(value)
                return
            }
        }
    }
}
