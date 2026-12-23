import Foundation
import HTTPTypes
import OpenAPIRuntime
import OpenAPIURLSession

public actor CoopAPI {
  let client: Client

  public init(serverURL: URL, token: String? = nil) {
    var middlewares: [any ClientMiddleware] = [ClientVersionMiddleware()]
    if let token {
      let authorization = BearerAuthorizationMiddleware(token: token)
      middlewares.append(authorization)
      if let telemetry = NativeTelemetryMiddleware.configured(for: serverURL, authorization: authorization) {
        middlewares.append(telemetry)
      }
    }
    // Last means closest to the transport, so a retry repeats the finished
    // request rather than rebuilding its headers.
    middlewares.append(RetryingMiddleware())
    client = Client(
      serverURL: serverURL,
      configuration: .init(dateTranscoder: FlexibleISO8601DateTranscoder()),
      transport: URLSessionTransport(),
      middlewares: middlewares
    )
  }
}

extension CoopAPI {
  public func setupStatus() async throws -> Components.Schemas.SetupStatus {
    let output = try await client.getSetupStatus()
    guard case .ok(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  public func familyDevices() async throws -> [Components.Schemas.FamilyDevice] {
    let output = try await client.listFamilyDevices()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setUpFamily(
    familyName: String,
    timezone: String,
    email: String,
    password: String
  ) async throws -> Components.Schemas.AuthChallenge {
    let request = Components.Schemas.SetupRequest(
      familyName: familyName,
      timezone: timezone,
      email: email,
      password: password
    )
    let output = try await client.setUpFamily(body: .json(request))
    guard case .created(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  public func logIn(email: String, password: String) async throws
    -> Components.Schemas.AuthChallenge {
    let credentials = Operations.LogInParent.Input.Body.JsonPayload(
      email: email,
      password: password
    )
    let output = try await client.logInParent(body: .json(credentials))
    switch output {
    case .ok(let response):
      return try response.body.json
    case .unauthorized:
      throw CoopAPIError.invalidCredentials
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func acceptInvitation(code: String, password: String) async throws
    -> Components.Schemas.AuthChallenge {
    let payload = Operations.AcceptParentInvitation.Input.Body.JsonPayload(
      code: code,
      password: password
    )
    let output = try await client.acceptParentInvitation(body: .json(payload))
    switch output {
    case .created(let response):
      return try response.body.json
    case .unauthorized:
      throw CoopAPIError.invalidInvitation
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func verifyTOTP(challenge: String, code: String) async throws
    -> Components.Schemas.Session {
    let payload = Operations.VerifyParentTOTP.Input.Body.JsonPayload(
      challenge: challenge,
      code: code
    )
    let output = try await client.verifyParentTOTP(body: .json(payload))
    switch output {
    case .ok(let response):
      return try response.body.json
    case .unauthorized:
      throw CoopAPIError.invalidCredentials
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func currentParent() async throws -> Components.Schemas.Parent {
    let output = try await client.getCurrentParent()
    switch output {
    case .ok(let response):
      return try response.body.json
    case .unauthorized:
      throw CoopAPIError.invalidSession
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func family() async throws -> Components.Schemas.Family {
    let output = try await client.getFamily()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func deleteFamily() async throws {
    guard case .noContent = try await client.deleteFamily() else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func auditEvents(limit: Int = 50) async throws -> [Components.Schemas.AuditEvent] {
    let query = Operations.ListAuditEvents.Input.Query(before: nil, limit: limit)
    let output = try await client.listAuditEvents(query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func familyQuota() async throws -> [Components.Schemas.QuotaStatus] {
    let output = try await client.getFamilyQuota()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setFamilyAPIKey(_ apiKey: String) async throws {
    let payload = Operations.SetFamilyAPIKey.Input.Body.JsonPayload(apiKey: apiKey)
    guard case .noContent = try await client.setFamilyAPIKey(body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func parents() async throws -> [Components.Schemas.Parent] {
    let output = try await client.listParents()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func inviteParent(
    email: String,
    admin: Bool,
    childIDs: [String]
  ) async throws -> Components.Schemas.Invitation {
    let payload = Operations.InviteParent.Input.Body.JsonPayload(
      email: email,
      role: admin ? .admin : .parent,
      childIds: admin ? [] : childIDs
    )
    let output = try await client.inviteParent(body: .json(payload))
    guard case .created(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setParentScope(parentID: String, childIDs: [String]) async throws {
    let path = Operations.SetParentScope.Input.Path(parentId: parentID)
    let payload = Operations.SetParentScope.Input.Body.JsonPayload(childIds: childIDs)
    guard case .noContent = try await client.setParentScope(path: path, body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func deleteParent(id: String) async throws {
    let path = Operations.DeleteParent.Input.Path(parentId: id)
    guard case .noContent = try await client.deleteParent(path: path) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func children() async throws -> [Components.Schemas.Child] {
    let output = try await client.listChildren()
    guard case .ok(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  @discardableResult
  public func createChild(name: String) async throws -> Components.Schemas.Child {
    let payload = Operations.CreateChild.Input.Body.JsonPayload(name: name)
    let output = try await client.createChild(body: .json(payload))
    guard case .created(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  @discardableResult
  public func updateChild(
    id: String,
    settings: Components.Schemas.ChildSettings
  ) async throws -> Components.Schemas.Child {
    let path = Operations.UpdateChild.Input.Path(childId: id)
    let output = try await client.updateChild(path: path, body: .json(settings))
    guard case .ok(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  public func deleteChild(id: String) async throws {
    let path = Operations.DeleteChild.Input.Path(childId: id)
    guard case .noContent = try await client.deleteChild(path: path) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func createPairingCode(childID: String) async throws -> Components.Schemas.PairingCode {
    let path = Operations.CreatePairingCode.Input.Path(childId: childID)
    let output = try await client.createPairingCode(path: path)
    guard case .created(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json
  }

  public func approveWebLinkAsParent(
    childID: String,
    linkID: String,
    approvalToken: String
  ) async throws {
    let path = Operations.ApproveWebLinkAsParent.Input.Path(
      childId: childID,
      linkId: linkID
    )
    let payload = Components.Schemas.WebLinkApproval(
      approvalToken: approvalToken
    )
    guard case .noContent = try await client.approveWebLinkAsParent(
      path: path,
      body: .json(payload)
    ) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func childDevices(childID: String) async throws -> [Components.Schemas.Device] {
    let path = Operations.ListChildDevices.Input.Path(childId: childID)
    let output = try await client.listChildDevices(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func revokeChildDevice(id: String) async throws {
    let path = Operations.RevokeChildDevice.Input.Path(deviceId: id)
    guard case .noContent = try await client.revokeChildDevice(path: path) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func updateChildDevice(id: String, allowSelfUnpair: Bool) async throws
    -> Components.Schemas.Device {
    let path = Operations.UpdateChildDevice.Input.Path(deviceId: id)
    let body = Operations.UpdateChildDevice.Input.Body.json(
      .init(allowSelfUnpair: allowSelfUnpair)
    )
    let output = try await client.updateChildDevice(path: path, body: body)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func registerParentPushToken(_ token: String) async throws {
    let payload = Components.Schemas.PushTokenBody(token: token)
    guard case .noContent = try await client.saveParentPushToken(body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func unregisterParentPushToken(_ token: String) async throws {
    let path = Operations.DeleteParentPushToken.Input.Path(token: token)
    guard case .noContent = try await client.deleteParentPushToken(path: path) else {
      throw CoopAPIError.unexpectedResponse
    }
  }
}

public enum CoopAPIError: LocalizedError {
  case invalidCredentials
  case invalidInvitation
  case invalidPairingCode
  case invalidSession
  case searchBudgetExhausted
  case shortsDisabled
  case unexpectedResponse

  public var errorDescription: String? {
    switch self {
    case .invalidCredentials:
      "That email and password did not match."
    case .invalidInvitation:
      "That invitation is invalid, expired, or has already been used."
    case .invalidPairingCode:
      "That pairing code is invalid, expired, or has already been used."
    case .invalidSession:
      "Your parent session has expired. Sign in again."
    case .searchBudgetExhausted:
      "The family’s YouTube search budget is used up for today. Try again after it resets."
    case .shortsDisabled:
      "Shorts are not enabled for this child."
    case .unexpectedResponse:
      "The Coop server returned an unexpected response."
    }
  }
}

public struct ChildPairing: Sendable {
  public let token: String
  public let profile: Components.Schemas.ChildProfile
}

public enum ChildReaction: Sendable, Equatable {
  case like
  case dislike
}

public enum PlaybackLeaseState: Sendable {
  case started
  case heartbeat
  case stopped
}

/// Reports what this build is on every request, so a parent can see which
/// family devices are still running an old application.
private struct ClientVersionMiddleware: ClientMiddleware {
  private static let build = Bundle.main.object(
    forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
  private static let version = Bundle.main.object(
    forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""

  func intercept(
    _ request: HTTPRequest,
    body: HTTPBody?,
    baseURL: URL,
    operationID: String,
    next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
  ) async throws -> (HTTPResponse, HTTPBody?) {
    var request = request
    if let name = HTTPField.Name("X-Coop-Client-Build"), !Self.build.isEmpty {
      request.headerFields[name] = Self.build
    }
    if let name = HTTPField.Name("X-Coop-Client-Version"), !Self.version.isEmpty {
      request.headerFields[name] = Self.version
    }
    return try await next(request, body, baseURL)
  }
}

private struct BearerAuthorizationMiddleware: ClientMiddleware {
  let token: String

  func intercept(
    _ request: HTTPRequest,
    body: HTTPBody?,
    baseURL: URL,
    operationID: String,
    next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?)
  ) async throws -> (HTTPResponse, HTTPBody?) {
    var request = request
    request.headerFields[.authorization] = "Bearer \(token)"
    return try await next(request, body, baseURL)
  }
}
