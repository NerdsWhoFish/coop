import Foundation
import HTTPTypes
import Testing

@testable import CoopKit

@Test(.timeLimit(.minutes(1)))
func nativeTelemetryReportsOnlyTheAllowedEventWithSharedTraceContext() async throws {
  let (events, delivery) = AsyncStream<(Components.Schemas.NativeClientEvent, String)>.makeStream()
  let reporter = NativeTelemetryReporter { event, traceparent in
    delivery.yield((event, traceparent))
  }
  let tracer = NativeTelemetryMiddleware(reporter: reporter)
  let traceHeader = try #require(HTTPField.Name("traceparent"))
  let baseURL = try #require(URL(string: "https://coop.example"))
  let request = HTTPRequest(
    method: .get, scheme: "https", authority: "coop.example", path: "/feed?sentinel=secret"
  )
  let context = TraceHeaderCapture()

  let (result, _) = try await tracer.intercept(
    request, body: nil, baseURL: baseURL, operationID: "getChildFeed"
  ) { forwarded, _, _ in
    await context.store(forwarded.headerFields[traceHeader])
    var response = HTTPResponse(status: .ok)
    response.headerFields[NativeTelemetryMiddleware.capability] = "1"
    return (response, nil)
  }
  #expect(result.status == .ok)

  var iterator = events.makeAsyncIterator()
  let (event, traceparent) = try #require(await iterator.next())
  let encoded = try JSONEncoder().encode(event)
  let fields = try #require(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
  #expect(Set(fields.keys) == ["operation", "outcome", "durationMs"])
  #expect(fields["operation"] as? String == "child.feed")
  #expect(fields["outcome"] as? String == "success")
  #expect(traceparent == (await context.value))
  #expect(traceparent.wholeMatch(of: /00-[0-9a-f]{32}-[0-9a-f]{16}-01/) != nil)
}

@Test
func nativeTelemetryDoesNotTraceUnapprovedOperations() async throws {
  let reporter = NativeTelemetryReporter { _, _ in
    Issue.record("An excluded operation produced a native event")
  }
  let tracer = NativeTelemetryMiddleware(reporter: reporter)
  let traceHeader = try #require(HTTPField.Name("traceparent"))
  let baseURL = try #require(URL(string: "https://coop.example"))
  let request = HTTPRequest(
    method: .get, scheme: "https", authority: "coop.example", path: "/videos/private"
  )
  let (result, _) = try await tracer.intercept(
    request, body: nil, baseURL: baseURL, operationID: "getChildVideo"
  ) { forwarded, _, _ in
    #expect(forwarded.headerFields[traceHeader] == nil)
    return (HTTPResponse(status: .ok), nil)
  }
  #expect(result.status == .ok)
}

private actor TraceHeaderCapture {
  private(set) var value: String?

  func store(_ value: String?) {
    self.value = value
  }
}
