// Package api serves Coop's HTTP surface: a parent side behind a session, and
// a read-mostly child side behind a paired device token.
package api

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"net/netip"
	"time"

	"github.com/cenkalti/backoff/v5"
	"github.com/google/uuid"

	"github.com/nerdswhofish/coop/internal/config"
	"github.com/nerdswhofish/coop/internal/crypto"
	"github.com/nerdswhofish/coop/internal/feed"
	"github.com/nerdswhofish/coop/internal/push"
	"github.com/nerdswhofish/coop/internal/store"
	"github.com/nerdswhofish/coop/internal/version"
	"github.com/nerdswhofish/coop/internal/youtube"
	"github.com/nerdswhofish/coop/internal/youtubeclient"
)

// Deps is everything the HTTP layer needs. Assembled by the composition root
// so this package constructs nothing it does not own.
type Deps struct {
	Config   *config.Config
	Logger   *slog.Logger
	Accounts *store.Accounts
	Rules    *store.Rules
	Catalog  *store.Catalog
	Activity *store.Activity
	Audit    *store.Audit
	Feed     *feed.Service
	Quota    *store.QuotaStore
	Sealer   *crypto.Sealer
	YouTube  *youtubeclient.Factory
	DB       *store.DB
	Now      func() time.Time
	Web      http.Handler

	// A nil service disables delivery for its platform.
	Push        *push.Service
	AndroidPush *push.AndroidService
}

// Server routes and serves the API.
type Server struct {
	deps                 Deps
	mux                  *http.ServeMux
	trustedProxyPrefixes []netip.Prefix
	nativeEventLimit     nativeEventLimit
}

// NewServer wires the routes.
func NewServer(deps Deps) (*Server, error) {
	if deps.Config == nil {
		return nil, errors.New("api: config is required")
	}
	if deps.YouTube == nil {
		return nil, errors.New("api: YouTube client factory is required")
	}
	if deps.Logger == nil {
		deps.Logger = slog.Default()
	}
	if deps.Now == nil {
		deps.Now = time.Now
	}

	prefixes := make([]netip.Prefix, 0, len(deps.Config.Server.TrustedProxyCIDRs))
	for _, raw := range deps.Config.Server.TrustedProxyCIDRs {
		prefix, err := netip.ParsePrefix(raw)
		if err != nil {
			return nil, errors.New("api: invalid trusted proxy CIDR " + raw)
		}
		prefixes = append(prefixes, prefix)
	}

	s := &Server{deps: deps, mux: http.NewServeMux(), trustedProxyPrefixes: prefixes}
	s.routes()
	return s, nil
}

// Handler returns the fully wrapped handler.
func (s *Server) Handler() http.Handler {
	return s.securityHeaders(s.recoverPanics(s.logRequests(s.mux)))
}

func (s *Server) routes() {
	m := s.mux

	m.HandleFunc("GET /livez", s.handleLiveness)
	m.HandleFunc("GET /readyz", s.handleReadiness)
	m.HandleFunc("GET /healthz", s.handleReadiness)
	m.HandleFunc("GET /api/v1/healthz", s.handleReadiness)
	m.HandleFunc("GET /version", s.handleVersion)
	if s.deps.Web != nil {
		m.Handle("GET /", s.deps.Web)
	}

	// Setup and sign-in are the only unauthenticated write paths.
	m.HandleFunc("GET /api/v1/setup", s.handle(s.handleSetupStatus))
	m.HandleFunc("POST /api/v1/setup", s.handle(s.handleSetup))
	m.HandleFunc("POST /api/v1/parent/auth/login", s.handle(s.handleLogin))
	m.HandleFunc("POST /api/v1/parent/auth/totp/verify", s.handle(s.handleVerifyTOTP))
	m.HandleFunc("POST /api/v1/parent/auth/invitation", s.handle(s.handleAcceptParentInvitation))
	m.HandleFunc("POST /api/v1/web/link", s.handle(s.handleCreateWebLink))
	m.HandleFunc("GET /api/v1/web/link/{linkId}", s.handle(s.handleWebLinkStatus))
	m.HandleFunc("POST /api/v1/web/link/{linkId}/redeem", s.handle(s.handleRedeemWebLink))
	m.HandleFunc("POST /api/v1/web/pair", s.handle(s.handleWebPair))

	parent := func(pattern string, h parentHandler) {
		m.HandleFunc(pattern, s.handle(s.withParent(h)))
	}
	child := func(pattern string, h childHandler) {
		m.HandleFunc(pattern, s.handle(s.withChild(h)))
	}

	parent("GET /api/v1/parent/me", s.handleParentMe)
	parent("POST /api/v1/parent/client-events", s.handleParentClientEvent)
	parent("GET /api/v1/parent/audit", s.handleAuditEvents)

	parent("GET /api/v1/parent/family", s.handleGetFamily)
	parent("PATCH /api/v1/parent/family", s.handleUpdateFamily)
	parent("DELETE /api/v1/parent/family", s.handleDeleteFamily)
	parent("PUT /api/v1/parent/family/api-key", s.handleSetAPIKey)
	parent("GET /api/v1/parent/family/quota", s.handleQuota)
	parent("GET /api/v1/parent/family/channel-weights", s.handleFamilyChannelWeights)
	parent("PUT /api/v1/parent/family/channel-weights/{channelId}", s.handleSetFamilyChannelWeight)

	parent("GET /api/v1/parent/parents", s.handleListParents)
	parent("POST /api/v1/parent/parents/invite", s.handleInviteParent)
	parent("DELETE /api/v1/parent/parents/{parentId}", s.handleDeleteParent)
	parent("PUT /api/v1/parent/parents/{parentId}/scope", s.handleSetScope)

	parent("GET /api/v1/parent/children", s.handleListChildren)
	parent("POST /api/v1/parent/children", s.handleCreateChild)
	parent("GET /api/v1/parent/children/{childId}", s.handleGetChild)
	parent("PATCH /api/v1/parent/children/{childId}", s.handleUpdateChild)
	parent("DELETE /api/v1/parent/children/{childId}", s.handleDeleteChild)
	parent("GET /api/v1/parent/children/{childId}/recommendations", s.handleChildRecommendations)
	parent("GET /api/v1/parent/children/{childId}/channel-weights", s.handleChildChannelWeights)
	parent("PUT /api/v1/parent/children/{childId}/channel-weights/{channelId}", s.handleSetChildChannelWeight)
	parent("GET /api/v1/parent/playback", s.handleActivePlayback)
	parent("GET /api/v1/parent/children/{childId}/video-blocks", s.handleListVideoBlocks)
	parent("PUT /api/v1/parent/children/{childId}/video-blocks/{videoId}", s.handleBlockVideo)
	parent("DELETE /api/v1/parent/children/{childId}/video-blocks/{videoId}", s.handleUnblockVideo)

	parent("POST /api/v1/parent/children/{childId}/pairing-code", s.handleCreatePairingCode)
	parent("POST /api/v1/parent/children/{childId}/web-links/{linkId}/approve", s.handleApproveWebLinkAsParent)
	parent("GET /api/v1/parent/children/{childId}/devices", s.handleListDevices)
	parent("GET /api/v1/parent/devices", s.handleFamilyDevices)
	parent("PATCH /api/v1/parent/devices/{deviceId}", s.handleUpdateDevice)
	parent("DELETE /api/v1/parent/devices/{deviceId}", s.handleRevokeDevice)

	parent("GET /api/v1/parent/allowlist/global", s.handleGlobalAllowlist)
	parent("PUT /api/v1/parent/allowlist/global", s.handleAllowGlobally)
	parent("DELETE /api/v1/parent/allowlist/global/{channelId}", s.handleDisallowGlobally)

	parent("GET /api/v1/parent/children/{childId}/allowlist", s.handleChildAllowlist)
	parent("PUT /api/v1/parent/children/{childId}/allowlist", s.handleAllowForChild)
	parent("DELETE /api/v1/parent/children/{childId}/allowlist/{channelId}", s.handleDisallowForChild)
	parent("PUT /api/v1/parent/children/{childId}/denylist/{channelId}", s.handleDenyForChild)
	parent("DELETE /api/v1/parent/children/{childId}/denylist/{channelId}", s.handleUndenyForChild)

	parent("GET /api/v1/parent/blocklist", s.handleBlocklist)
	parent("PUT /api/v1/parent/blocklist", s.handleBlockChannel)
	parent("DELETE /api/v1/parent/blocklist/{channelId}", s.handleUnblockChannel)

	parent("GET /api/v1/parent/keywords", s.handleListKeywords)
	parent("POST /api/v1/parent/keywords", s.handleCreateKeyword)
	parent("PATCH /api/v1/parent/keywords/{keywordId}", s.handleUpdateKeyword)
	parent("DELETE /api/v1/parent/keywords/{keywordId}", s.handleDeleteKeyword)

	parent("GET /api/v1/parent/requests", s.handleListRequests)
	parent("POST /api/v1/parent/requests/{requestId}/approve", s.handleApproveRequest)
	parent("POST /api/v1/parent/requests/{requestId}/deny", s.handleDenyRequest)

	parent("PUT /api/v1/parent/push-token", s.handleSaveParentPushToken)
	parent("DELETE /api/v1/parent/push-token/{token}", s.handleDeleteParentPushToken)

	parent("GET /api/v1/parent/children/{childId}/suppressions", s.handleListSuppressions)
	parent("POST /api/v1/parent/suppressions/{suppressionId}/override", s.handleOverrideSuppression)

	parent("GET /api/v1/parent/search/channels", s.handleParentSearchChannels)

	m.HandleFunc("POST /api/v1/child/pair", s.handle(s.handlePair))
	child("GET /api/v1/child/me", s.handleChildMe)
	child("POST /api/v1/child/client-events", s.handleChildClientEvent)
	child("PUT /api/v1/child/android-push-token", s.handleSaveAndroidPushToken)
	child("DELETE /api/v1/child/android-push-token", s.handleDeleteAndroidPushToken)
	child("GET /api/v1/child/feed", s.handleChildFeed)
	child("GET /api/v1/child/discovery", s.handleChildDiscovery)
	child("GET /api/v1/child/shorts", s.handleChildShorts)
	child("GET /api/v1/child/subscriptions", s.handleChildSubscriptions)
	child("PUT /api/v1/child/subscriptions/{channelId}", s.handleSubscribe)
	child("DELETE /api/v1/child/subscriptions/{channelId}", s.handleUnsubscribe)
	child("GET /api/v1/child/channels/{channelId}", s.handleChildChannel)
	child("GET /api/v1/child/search", s.handleChildSearch)
	child("GET /api/v1/child/videos/{videoId}", s.handleWatch)
	child("GET /api/v1/child/videos/{videoId}/channel", s.handleLocateVideoChannel)
	child("PUT /api/v1/child/videos/{videoId}/reaction", s.handleSetReaction)
	child("DELETE /api/v1/child/videos/{videoId}/reaction", s.handleClearReaction)
	child("POST /api/v1/child/videos/{videoId}/watch", s.handleRecordWatch)
	child("PUT /api/v1/child/playback", s.handlePlaybackLease)
	child("GET /api/v1/child/requests", s.handleChildRequests)
	child("POST /api/v1/child/requests", s.handleRaiseRequest)
	child("PUT /api/v1/child/push-token", s.handleSaveChildPushToken)
	child("POST /api/v1/child/web-links/{linkId}/approve", s.handleApproveWebLinkAsChild)
	child("DELETE /api/v1/child/session", s.handleWebLogout)

	// Thumbnails are proxied so a child device never talks to a Google host
	// for images, and so one fewer domain has to be allowed by a filter.
	m.HandleFunc("GET /api/v1/thumb/{videoId}", s.handleThumbnail)
}

// handlerFunc is a handler that may fail, so the error path is written once.
type handlerFunc func(http.ResponseWriter, *http.Request) error

func (s *Server) handle(h handlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if err := h(w, r); err != nil {
			writeError(w, r, s.deps.Logger, err)
		}
	}
}

func (s *Server) handleLiveness(w http.ResponseWriter, _ *http.Request) {
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write([]byte("ok\n"))
}

func (s *Server) handleReadiness(w http.ResponseWriter, r *http.Request) {
	if err := databaseReady(r.Context(), s.deps.DB.SQL().PingContext); err != nil {
		s.deps.Logger.ErrorContext(r.Context(), "database readiness failed", "error", err)
		http.Error(w, "database unreachable", http.StatusServiceUnavailable)
		return
	}
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write([]byte("ok\n"))
}

func databaseReady(ctx context.Context, ping func(context.Context) error) error {
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	_, err := backoff.Retry(ctx, func() (struct{}, error) {
		if err := ctx.Err(); err != nil {
			return struct{}{}, backoff.Permanent(err)
		}
		return struct{}{}, ping(ctx)
	}, backoff.WithBackOff(backoff.NewConstantBackOff(100*time.Millisecond)), backoff.WithMaxTries(3))
	return err
}

func (s *Server) handleVersion(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, s.deps.Logger, http.StatusOK, map[string]string{
		"version": version.Version,
		"commit":  version.Commit,
		"built":   version.Date,
	})
}

// youtubeFor builds a client bound to one family's API key. Built per request
// rather than cached, since a stale client would keep spending against a key
// the parent has already replaced.
func (s *Server) youtubeFor(ctx context.Context, familyID uuid.UUID) (*youtube.Client, error) {
	client, err := s.deps.YouTube.ForFamily(ctx, familyID)
	if errors.Is(err, youtubeclient.ErrNoAPIKey) {
		return nil, conflict("no_api_key", "this family has no YouTube API key configured")
	}
	if err != nil {
		return nil, internal(err)
	}
	return client, nil
}
