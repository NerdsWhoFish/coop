extension CoopAPI {
  public func globalAllowlist() async throws -> [Components.Schemas.ApprovedChannel] {
    let output = try await client.getGlobalAllowlist()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func childAllowlist(childID: String) async throws
    -> [Components.Schemas.EffectiveChannel] {
    let path = Operations.GetChildAllowlist.Input.Path(childId: childID)
    let output = try await client.getChildAllowlist(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func childRecommendations(
    childID: String,
    limit: Int = 30,
    cursor: String? = nil
  ) async throws -> Components.Schemas.RecommendationPage {
    let path = Operations.GetChildRecommendations.Input.Path(childId: childID)
    let query = Operations.GetChildRecommendations.Input.Query(limit: limit, cursor: cursor)
    let output = try await client.getChildRecommendations(path: path, query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func childChannelWeights(childID: String) async throws
    -> [Components.Schemas.ChannelWeight] {
    let path = Operations.GetChildChannelWeights.Input.Path(childId: childID)
    let output = try await client.getChildChannelWeights(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func familyChannelWeights() async throws -> [Components.Schemas.ChannelWeight] {
    let output = try await client.getFamilyChannelWeights()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func activePlayback(cursor: String? = nil) async throws
    -> Components.Schemas.PlaybackPage {
    let query = Operations.ListActivePlayback.Input.Query(cursor: cursor)
    let output = try await client.listActivePlayback(query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func videoBlocks(childID: String) async throws -> [Components.Schemas.VideoBlock] {
    let path = Operations.ListVideoBlocks.Input.Path(childId: childID)
    let output = try await client.listVideoBlocks(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func setVideoBlocked(_ blocked: Bool, videoID: String, childID: String) async throws {
    if blocked {
      let path = Operations.BlockVideoForChild.Input.Path(childId: childID, videoId: videoID)
      guard case .noContent = try await client.blockVideoForChild(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    } else {
      let path = Operations.UnblockVideoForChild.Input.Path(childId: childID, videoId: videoID)
      guard case .noContent = try await client.unblockVideoForChild(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func setChildChannelWeight(_ weight: Int, channelID: String, childID: String)
    async throws {
    let path = Operations.SetChildChannelWeight.Input.Path(
      childId: childID,
      channelId: channelID
    )
    let payload = Operations.SetChildChannelWeight.Input.Body.JsonPayload(weight: weight)
    guard
      case .noContent = try await client.setChildChannelWeight(path: path, body: .json(payload))
    else { throw CoopAPIError.unexpectedResponse }
  }

  public func setFamilyChannelWeight(_ weight: Int, channelID: String) async throws {
    let path = Operations.SetFamilyChannelWeight.Input.Path(channelId: channelID)
    let payload = Operations.SetFamilyChannelWeight.Input.Body.JsonPayload(weight: weight)
    guard
      case .noContent = try await client.setFamilyChannelWeight(path: path, body: .json(payload))
    else { throw CoopAPIError.unexpectedResponse }
  }

  public func blocklist() async throws -> [Components.Schemas.BlockedChannel] {
    let output = try await client.getChannelBlocklist()
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func keywords(childID: String? = nil) async throws -> [Components.Schemas.Keyword] {
    let query = Operations.ListKeywords.Input.Query(childId: childID)
    let output = try await client.listKeywords(query: query)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func searchChannels(query: String) async throws -> [Components.Schemas.Channel] {
    let input = Operations.SearchChannelsForParent.Input.Query(q: query)
    let output = try await client.searchChannelsForParent(query: input)
    switch output {
    case .ok(let response):
      return try response.body.json
    case .tooManyRequests:
      throw CoopAPIError.searchBudgetExhausted
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func allowChannel(_ channelID: String, childID: String? = nil) async throws {
    if let childID {
      let path = Operations.AllowChannelForChild.Input.Path(childId: childID)
      let payload = Operations.AllowChannelForChild.Input.Body.JsonPayload(channelId: channelID)
      guard
        case .noContent = try await client.allowChannelForChild(path: path, body: .json(payload))
      else { throw CoopAPIError.unexpectedResponse }
    } else {
      let payload = Operations.AllowChannelGlobally.Input.Body.JsonPayload(channelId: channelID)
      guard case .noContent = try await client.allowChannelGlobally(body: .json(payload)) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func removeChannel(_ channelID: String, childID: String? = nil) async throws {
    if let childID {
      let path = Operations.DisallowChannelForChild.Input.Path(
        childId: childID,
        channelId: channelID
      )
      guard case .noContent = try await client.disallowChannelForChild(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    } else {
      let path = Operations.DisallowChannelGlobally.Input.Path(channelId: channelID)
      guard case .noContent = try await client.disallowChannelGlobally(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func setChannelDenied(_ denied: Bool, channelID: String, childID: String) async throws {
    if denied {
      let path = Operations.DenyChannelForChild.Input.Path(childId: childID, channelId: channelID)
      guard case .noContent = try await client.denyChannelForChild(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    } else {
      let path = Operations.RemoveChildChannelDenial.Input.Path(
        childId: childID,
        channelId: channelID
      )
      guard case .noContent = try await client.removeChildChannelDenial(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  public func setChannelBlocked(_ blocked: Bool, channelID: String, reason: String? = nil)
    async throws {
    if blocked {
      let payload = Operations.BlockChannel.Input.Body.JsonPayload(
        channelId: channelID, reason: reason)
      guard case .noContent = try await client.blockChannel(body: .json(payload)) else {
        throw CoopAPIError.unexpectedResponse
      }
    } else {
      let path = Operations.UnblockChannel.Input.Path(channelId: channelID)
      guard case .noContent = try await client.unblockChannel(path: path) else {
        throw CoopAPIError.unexpectedResponse
      }
    }
  }

  @discardableResult
  public func createKeyword(
    term: String,
    childID: String?,
    matchTitle: Bool = true,
    matchTags: Bool = true,
    matchDescription: Bool = false,
    wholeWord: Bool = true
  ) async throws -> Components.Schemas.Keyword {
    let payload = Components.Schemas.KeywordInput(
      term: term,
      childId: childID,
      matchTitle: matchTitle,
      matchTags: matchTags,
      matchDescription: matchDescription,
      wholeWord: wholeWord
    )
    let output = try await client.createKeyword(body: .json(payload))
    guard case .created(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json
  }

  public func deleteKeyword(id: String) async throws {
    let path = Operations.DeleteKeyword.Input.Path(keywordId: id)
    guard case .noContent = try await client.deleteKeyword(path: path) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func suppressions(childID: String) async throws -> [Components.Schemas.Suppression] {
    let path = Operations.ListSuppressions.Input.Path(childId: childID)
    let output = try await client.listSuppressions(path: path)
    guard case .ok(let response) = output else { throw CoopAPIError.unexpectedResponse }
    return try response.body.json.items
  }

  public func overrideSuppression(id: String, familyWide: Bool) async throws {
    let path = Operations.OverrideSuppression.Input.Path(suppressionId: id)
    let payload = Operations.OverrideSuppression.Input.Body.JsonPayload(
      scope: familyWide ? .family : .child
    )
    guard case .noContent = try await client.overrideSuppression(path: path, body: .json(payload))
    else { throw CoopAPIError.unexpectedResponse }
  }

  public func pendingRequests() async throws -> [Components.Schemas.Request] {
    let query = Operations.ListParentRequests.Input.Query(status: .pending)
    let output = try await client.listParentRequests(query: query)
    guard case .ok(let response) = output else {
      throw CoopAPIError.unexpectedResponse
    }
    return try response.body.json.items
  }

  /// The channel behind a tapped video, or nil when Coop will not reveal it.
  public func locateVideoChannel(id: String) async throws -> String? {
    let path = Operations.LocateVideoChannel.Input.Path(videoId: id)
    switch try await client.locateVideoChannel(path: path) {
    case .ok(let response):
      return try response.body.json.channelId
    case .notFound:
      return nil
    default:
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func approveRequest(id: String, globally: Bool) async throws {
    let path = Operations.ApproveRequest.Input.Path(requestId: id)
    let payload = Operations.ApproveRequest.Input.Body.JsonPayload(
      scope: globally ? .global : .child
    )
    guard case .noContent = try await client.approveRequest(path: path, body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }

  public func denyRequest(id: String, blockChannel: Bool) async throws {
    let path = Operations.DenyRequest.Input.Path(requestId: id)
    let payload = Operations.DenyRequest.Input.Body.JsonPayload(block: blockChannel)
    guard case .noContent = try await client.denyRequest(path: path, body: .json(payload)) else {
      throw CoopAPIError.unexpectedResponse
    }
  }
}
