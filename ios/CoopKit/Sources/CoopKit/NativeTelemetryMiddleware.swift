import Foundation
import HTTPTypes
import OpenAPIRuntime
import OpenAPIURLSession
import OSLog

enum NativeTelemetryTransport {
  static let shared: URLSessionTransport = {
    let configuration = URLSessionConfiguration.ephemeral
    configuration.timeoutIntervalForRequest = 3
    configuration.timeoutIntervalForResource = 3
    configuration.httpShouldSetCookies = false
    let session = URLSession(configuration: configuration, delegate: RejectRedirects(), delegateQueue: nil)
    return URLSessionTransport(configuration: .init(session: session))
  }()

  private final class RejectRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(
      _ session: URLSession,
      task: URLSessionTask,
      willPerformHTTPRedirection response: HTTPURLResponse,
      newRequest request: URLRequest,
      completionHandler: @escaping @Sendable (URLRequest?) -> Void
    ) {
      completionHandler(nil)
    }
  }
}

actor NativeTelemetryReporter {
  typealias Delivery = @Sendable (Components.Schemas.NativeClientEvent, String) async throws -> Void

  private let deliver: Delivery
  private let logger = Logger(subsystem: "coop", category: "native-telemetry")
  private var enabled = false
  private var sending = false
  private var nextSend = ContinuousClock.now

  init(deliver: @escaping Delivery) {
    self.deliver = deliver
  }

  func observe(response: HTTPResponse) {
    if response.headerFields[NativeTelemetryMiddleware.capability] == "1" {
      enabled = true
    } else if response.status.code < 500 {
      enabled = false
    }
  }

  func report(_ event: Components.Schemas.NativeClientEvent, traceparent: String) {
    let now = ContinuousClock.now
    guard enabled, !sending, now >= nextSend else { return }
    sending = true
    nextSend = now.advanced(by: .seconds(2))
    Task {
      defer { sending = false }
      do {
        try await deliver(event, traceparent)
      } catch {
        logger.debug("Native event delivery failed")
      }
    }
  }
}

struct NativeTelemetryMiddleware: ClientMiddleware {
  static let capability = HTTPField.Name("X-Coop-Native-Telemetry")!
  private static let traceHeader = HTTPField.Name("traceparent")!
  let reporter: NativeTelemetryReporter

  static func configured(for serverURL: URL, authorization: any ClientMiddleware) -> Self? {
    guard serverURL.scheme?.lowercased() == "https" else { return nil }
    let client = Client(
      serverURL: serverURL, transport: NativeTelemetryTransport.shared, middlewares: [authorization]
    )
    return Self(reporter: .init { event, traceparent in
      if event.operation.rawValue.hasPrefix("parent.") {
        guard case .noContent = try await client.reportParentClientEvent(
          headers: .init(traceparent: traceparent), body: .json(event)
        ) else { throw CoopAPIError.unexpectedResponse }
      } else {
        guard case .noContent = try await client.reportChildClientEvent(
          headers: .init(traceparent: traceparent), body: .json(event)
        ) else { throw CoopAPIError.unexpectedResponse }
      }
    })
  }

  func intercept(
    _ request: HTTPRequest,
    body: HTTPBody?,
    baseURL: URL,
    operationID: String,
    next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
  ) async throws -> (HTTPResponse, HTTPBody?) {
    guard let operation = Self.operation(for: operationID) else {
      return try await next(request, body, baseURL)
    }

    let started = ContinuousClock.now
    let traceID = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
    let spanID = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(16)
    let traceparent = "00-\(traceID)-\(spanID)-01"
    var tracedRequest = request
    tracedRequest.headerFields[Self.traceHeader] = traceparent
    do {
      let result = try await next(tracedRequest, body, baseURL)
      await reporter.observe(response: result.0)
      let outcome: Components.Schemas.NativeOutcome = result.0.status.code < 400 ? .success : .failure
      await report(operation, outcome: outcome, started: started, traceparent: traceparent)
      return result
    } catch {
      if !Task.isCancelled && (error as? URLError)?.code != .cancelled {
        await report(operation, outcome: .failure, started: started, traceparent: traceparent)
      }
      throw error
    }
  }

  private func report(
    _ operation: Components.Schemas.NativeOperation,
    outcome: Components.Schemas.NativeOutcome,
    started: ContinuousClock.Instant,
    traceparent: String
  ) async {
    // Successful heartbeats are frequent and carry no diagnostic value.
    guard operation.rawValue != "child.playback" || outcome == .failure else { return }
    let elapsed = started.duration(to: .now).components
    let milliseconds = elapsed.seconds * 1_000 + elapsed.attoseconds / 1_000_000_000_000_000
    let event = Components.Schemas.NativeClientEvent(
      operation: operation, outcome: outcome, durationMs: Int(min(milliseconds, 120_000))
    )
    await reporter.report(event, traceparent: traceparent)
  }

  private static func operation(for id: String) -> Components.Schemas.NativeOperation? {
    let name: String
    switch id {
    case "getCurrentParent": name = "parent.session"
    case "getFamily": name = "parent.family"
    case "listFamilyDevices": name = "parent.devices"
    case "getChildProfile": name = "child.session"
    case "getChildFeed": name = "child.feed"
    case "getChildDiscovery": name = "child.discovery"
    case "updatePlaybackLease": name = "child.playback"
    default: return nil
    }
    return Components.Schemas.NativeOperation(rawValue: name)
  }
}
