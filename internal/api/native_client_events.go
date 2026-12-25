package api

import (
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"sync"
	"time"

	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/codes"
	"go.opentelemetry.io/otel/propagation"
	"go.opentelemetry.io/otel/trace"

	"github.com/nerdswhofish/coop/internal/auth"
)

const nativeTelemetryHeader = "X-Coop-Native-Telemetry"
const nativePlatformHeader = "X-Coop-Client-Platform"

type nativeClientEvent struct {
	Operation  string `json:"operation"`
	Outcome    string `json:"outcome"`
	DurationMS *int   `json:"durationMs"`
}

type nativeEventLimit struct {
	mu     sync.Mutex
	minute time.Time
	count  int
}

func (l *nativeEventLimit) allow(now time.Time) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	if minute := now.Truncate(time.Minute); !minute.Equal(l.minute) {
		l.minute, l.count = minute, 0
	}
	if l.count >= 120 {
		return false
	}
	l.count++
	return true
}

func (s *Server) handleParentClientEvent(w http.ResponseWriter, r *http.Request, _ auth.Parent) error {
	return s.recordNativeClientEvent(w, r, "parent")
}

func (s *Server) handleChildClientEvent(w http.ResponseWriter, r *http.Request, _ auth.Child) error {
	if auth.BearerToken(r.Header.Get("Authorization")) == "" {
		return unauthorized()
	}
	return s.recordNativeClientEvent(w, r, "child")
}

func (s *Server) recordNativeClientEvent(w http.ResponseWriter, r *http.Request, app string) error {
	if !s.deps.Config.Server.NativeTelemetry {
		w.WriteHeader(http.StatusNotFound)
		return nil
	}
	platform := "ios"
	if supplied := r.Header.Values(nativePlatformHeader); app == "child" && len(supplied) != 0 {
		if len(supplied) != 1 || (supplied[0] != "ios" && supplied[0] != "android") {
			return badRequest("invalid client platform")
		}
		platform = supplied[0]
	}
	var event nativeClientEvent
	decoder := json.NewDecoder(http.MaxBytesReader(w, r.Body, 512))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(&event); err != nil || decoder.Decode(new(json.RawMessage)) != io.EOF {
		return badRequest("invalid client event")
	}
	if !event.allowedFor(app) || event.DurationMS == nil || *event.DurationMS < 0 || *event.DurationMS > 120000 {
		return badRequest("invalid client event")
	}
	remote := propagation.TraceContext{}.Extract(context.Background(), propagation.HeaderCarrier(r.Header))
	if !trace.SpanContextFromContext(remote).IsValid() {
		return badRequest("invalid client trace context")
	}
	now := s.deps.Now()
	if !s.nativeEventLimit.allow(now) {
		w.Header().Set("Retry-After", "60")
		w.WriteHeader(http.StatusTooManyRequests)
		return nil
	}

	duration := time.Duration(*event.DurationMS) * time.Millisecond
	ctx, span := otel.Tracer("coop/"+platform).Start(r.Context(), platform+"."+event.Operation,
		trace.WithSpanKind(trace.SpanKindClient),
		trace.WithTimestamp(now.Add(-duration)),
		trace.WithAttributes(
			attribute.String("client.platform", platform),
			attribute.String("coop.app", app),
			attribute.String("outcome", event.Outcome),
		),
	)
	defer span.End(trace.WithTimestamp(now))
	level := slog.LevelInfo
	if event.Outcome == "failure" {
		span.SetStatus(codes.Error, "client operation failed")
		level = slog.LevelWarn
	}
	s.deps.Logger.Log(ctx, level, "native.operation",
		"client_platform", platform, "app", app, "operation", event.Operation,
		"outcome", event.Outcome, "duration_ms", *event.DurationMS)
	w.WriteHeader(http.StatusNoContent)
	return nil
}

func (event nativeClientEvent) allowedFor(app string) bool {
	if event.Outcome != "success" && event.Outcome != "failure" {
		return false
	}
	switch event.Operation {
	case "parent.session", "parent.family", "parent.devices":
		return app == "parent"
	case "child.session", "child.feed", "child.discovery":
		return app == "child"
	case "child.playback":
		return app == "child" && event.Outcome == "failure"
	default:
		return false
	}
}
