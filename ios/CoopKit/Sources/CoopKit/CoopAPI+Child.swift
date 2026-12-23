import Foundation

extension CoopAPI {
  public func pairChildDevice(code: String, deviceName: String) async throws -> ChildPairing {
    let payload = Operations.PairChildDevice.Input.Body.JsonPayload(
      code: code,
      deviceName: deviceName
    )
    let output = try await client.pairChildDevice(body: .json(payload))
    switch output {
    case .ok(let response):
      let body = try response.body.json
      return ChildPairing(token: body.token, profile: body.child)
    case .badRequest:
      throw CoopAPIError.invalidPairingCode
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func childProfile() async throws -> Components.Schemas.ChildProfile {
    let output = try await client.getChildProfile()
    switch output {
    case .ok(let response):
      return try response.body.json
    case .unauthorized:
      throw CoopAPIError.invalidSession
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func approveWebLinkAsChild(linkID: String, approvalToken: String) async throws {
    let path = Operations.ApproveWebLinkAsChild.Input.Path(linkId: linkID)
    let payload = Components.Schemas.WebLinkApproval(
      approvalToken: approvalToken
    )
    guard case .noContent = try await client.approveWebLinkAsChild(
      path: path,
      body: .json(payload)
    ) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func childFeed(limit: Int? = nil) async throws -> [Components.Schemas.Video] {
    let query = Operations.GetChildFeed.Input.Query(limit: limit)
    let output = try await client.getChildFeed(query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json.items
  }

  public func childDiscovery(limit: Int = 4) async throws -> [Components.Schemas.Discovery] {
    let query = Operations.GetChildDiscovery.Input.Query(limit: limit)
    let output = try await client.getChildDiscovery(query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json.items
  }

  public func childShorts(
    session: String,
    offset: Int,
    limit: Int = 10
  ) async throws -> [Components.Schemas.Video] {
    let query = Operations.GetChildShorts.Input.Query(
      session: session,
      limit: limit,
      offset: offset
    )
    let output = try await client.getChildShorts(query: query)
    switch output {
    case .ok(let response):
      return try response.body.json.items
    case .notFound:
      throw CoopAPIError.shortsDisabled
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func childSubscriptions() async throws -> [Components.Schemas.Channel] {
    let output = try await client.listChildSubscriptions()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setSubscribed(_ subscribed: Bool, channelID: String) async throws {
    if subscribed {
      let path = Operations.SubscribeToChannel.Input.Path(channelId: channelID)
      guard case .noContent = try await client.subscribeToChannel(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    } else {
      let path = Operations.UnsubscribeFromChannel.Input.Path(channelId: channelID)
      guard case .noContent = try await client.unsubscribeFromChannel(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func childChannel(id: String) async throws -> Components.Schemas.ChannelPage {
    let path = Operations.GetChildChannel.Input.Path(channelId: id)
    let output = try await client.getChildChannel(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func searchForChild(query: String, channelID: String? = nil) async throws
    -> Components.Schemas.SearchResults {
    let query = Operations.SearchForChild.Input.Query(q: query, channelId: channelID)
    let output = try await client.searchForChild(query: query)
    switch output {
    case .ok(let response):
      return try response.body.json
    case .tooManyRequests:
      throw CoopAPIError.searchBudgetExhausted
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func childVideo(id: String) async throws -> Components.Schemas.WatchPage {
    let path = Operations.GetChildVideo.Input.Path(videoId: id)
    let output = try await client.getChildVideo(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setVideoReaction(_ reaction: ChildReaction?, videoID: String) async throws {
    if let reaction {
      let path = Operations.SetVideoReaction.Input.Path(videoId: videoID)
      let payload = Operations.SetVideoReaction.Input.Body.JsonPayload(
        kind: reaction == .like ? .like : .dislike
      )
      guard case .noContent = try await client.setVideoReaction(path: path, body: .json(payload))
      else { throw CoopAPIError.unexpectedResponse }
    } else {
      let path = Operations.ClearVideoReaction.Input.Path(videoId: videoID)
      guard case .noContent = try await client.clearVideoReaction(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func recordVideoWatch(videoID: String, startedAt: Date, secondsWatched: Int) async throws {
    let path = Operations.RecordVideoWatch.Input.Path(videoId: videoID)
    let payload = Operations.RecordVideoWatch.Input.Body.JsonPayload(
      startedAt: startedAt,
      secondsWatched: secondsWatched
    )
    guard case .noContent = try await client.recordVideoWatch(path: path, body: .json(payload))
    else { throw CoopAPIError.unexpectedResponse }
  }

  public func updatePlayback(
    videoID: String,
    state: PlaybackLeaseState
  ) async throws -> Bool {
    let apiState: Operations.UpdatePlaybackLease.Input.Body.JsonPayload.StatePayload =
      switch state {
      case .started: .started
      case .heartbeat: .heartbeat
      case .stopped: .stopped
      }
    let payload = Operations.UpdatePlaybackLease.Input.Body.JsonPayload(
      videoId: videoID,
      state: apiState
    )
    let output = try await client.updatePlaybackLease(body: .json(payload))
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json.allowed
  }

  public func childRequests() async throws -> [Components.Schemas.Request] {
    let output = try await client.listChildRequests()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  @discardableResult
  public func requestChannel(
    channelID: String,
    promptedByVideoID: String? = nil
  ) async throws -> Components.Schemas.Request {
    let payload = Operations.CreateChildRequest.Input.Body.JsonPayload(
      channelId: channelID,
      promptedByVideoId: promptedByVideoID
    )
    let output = try await client.createChildRequest(body: .json(payload))
    guard case .created(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func registerChildPushToken(_ token: String) async throws {
    let payload = Components.Schemas.PushTokenBody(token: token)
    guard case .noContent = try await client.saveChildPushToken(body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }
}
