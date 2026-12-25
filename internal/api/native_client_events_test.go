package api

import (
	"bytes"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/codes"
	"go.opentelemetry.io/otel/propagation"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	"go.opentelemetry.io/otel/sdk/trace/tracetest"
	"go.opentelemetry.io/otel/trace"

	"github.com/nerdswhofish/coop/internal/auth"
	"github.com/nerdswhofish/coop/internal/config"
	"github.com/nerdswhofish/coop/internal/telemetry"
)

const nativeTraceparent = "00-20202020202020202020202020202020-3030303030303030-01"
const nativeParentEvent = `{"operation":"parent.family","outcome":"success","durationMs":21}`
const nativeChildEvent = `{"operation":"child.playback","outcome":"failure","durationMs":21}`

func TestNativeEventCorrelatesBoundedClientSpanAndLog(t *testing.T) {
	var output bytes.Buffer
	recorder := tracetest.NewSpanRecorder()
	provider := sdktrace.NewTracerProvider(sdktrace.WithSpanProcessor(recorder))
	previousProvider := otel.GetTracerProvider()
	otel.SetTracerProvider(provider)
	t.Cleanup(func() {
		otel.SetTracerProvider(previousProvider)
		_ = provider.Shutdown(t.Context())
	})
	logger := slog.New(telemetry.LogHandler(slog.NewJSONHandler(&output, nil)))
	s := nativeEventServer(true, logger)
	handler := otelhttp.NewHandler(s.handle(func(w http.ResponseWriter, r *http.Request) error {
		return s.handleChildClientEvent(w, r, auth.Child{})
	}), "coop.http", otelhttp.WithTracerProvider(provider), otelhttp.WithPropagators(propagation.TraceContext{}))

	response := httptest.NewRecorder()
	handler.ServeHTTP(response, nativeEventRequest("/api/v1/child/client-events", nativeChildEvent))
	if response.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204", response.Code)
	}
	spans := recorder.Ended()
	if len(spans) != 2 || spans[0].Name() != "ios.child.playback" {
		t.Fatalf("did not export the child operation and relay spans: %v", spans)
	}
	operation := spans[0]
	if operation.SpanContext().TraceID().String() != "20202020202020202020202020202020" ||
		operation.Parent().SpanID() != spans[1].SpanContext().SpanID() ||
		operation.SpanKind() != trace.SpanKindClient ||
		operation.Status().Code != codes.Error ||
		operation.EndTime().Sub(operation.StartTime()) != 21*time.Millisecond {
		t.Fatalf("unexpected native operation span: %v", operation)
	}
	var log map[string]any
	if err := json.Unmarshal(output.Bytes(), &log); err != nil {
		t.Fatal(err)
	}
	if log["trace_id"] != operation.SpanContext().TraceID().String() ||
		log["span_id"] != operation.SpanContext().SpanID().String() ||
		log["msg"] != "native.operation" || log["operation"] != "child.playback" ||
		log["app"] != "child" || log["outcome"] != "failure" {
		t.Fatalf("unexpected correlated log: %v", log)
	}
}

func TestNativeRelayRejectsUnauthenticatedRequestsBeforeReadingPayload(t *testing.T) {
	s := nativeEventServer(true, slog.New(slog.NewTextHandler(io.Discard, nil)))
	s.mux = http.NewServeMux()
	s.routes()
	for _, endpoint := range []string{"/api/v1/parent/client-events", "/api/v1/child/client-events"} {
		request := httptest.NewRequest(http.MethodPost, endpoint, strings.NewReader(nativeParentEvent))
		response := httptest.NewRecorder()
		s.Handler().ServeHTTP(response, request)
		if response.Code != http.StatusUnauthorized {
			t.Errorf("%s status = %d, want 401", endpoint, response.Code)
		}
	}
}

func TestNativeAndroidEventUsesBoundedPlatform(t *testing.T) {
	var output bytes.Buffer
	s := nativeEventServer(true, slog.New(slog.NewJSONHandler(&output, nil)))
	handler := s.handle(func(w http.ResponseWriter, r *http.Request) error {
		return s.handleChildClientEvent(w, r, auth.Child{})
	})
	for _, tc := range []struct {
		platform []string
		want     int
	}{
		{[]string{"android"}, http.StatusNoContent},
		{[]string{"ios"}, http.StatusNoContent},
		{nil, http.StatusNoContent},
		{[]string{"sentinel"}, http.StatusBadRequest},
		{[]string{"android", "ios"}, http.StatusBadRequest},
	} {
		output.Reset()
		request := nativeEventRequest("/api/v1/child/client-events", nativeChildEvent)
		for _, platform := range tc.platform {
			request.Header.Add(nativePlatformHeader, platform)
		}
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, request)
		if response.Code != tc.want {
			t.Fatalf("platform %v status = %d, want %d", tc.platform, response.Code, tc.want)
		}
		if tc.want == http.StatusNoContent {
			platform := "ios"
			if len(tc.platform) != 0 {
				platform = tc.platform[0]
			}
			if !strings.Contains(output.String(), `"client_platform":"`+platform+`"`) {
				t.Fatalf("missing native attribution: %s", output.String())
			}
		} else if strings.Contains(output.String(), "native.operation") || strings.Contains(output.String(), "sentinel") {
			t.Fatalf("invalid platform reached telemetry: %s", output.String())
		}
	}
}

func TestNativeRelayRejectsUnsafePayloads(t *testing.T) {
	for _, tc := range []struct {
		name      string
		body      string
		trace     string
		enabled   bool
		hasBearer bool
		want      int
	}{
		{"disabled", nativeChildEvent, nativeTraceparent, false, true, 404},
		{"cookie only", nativeChildEvent, nativeTraceparent, true, false, 401},
		{"unknown field", `{"operation":"child.feed","outcome":"success","durationMs":1,"videoId":"sentinel"}`, nativeTraceparent, true, true, 400},
		{"wrong app", nativeParentEvent, nativeTraceparent, true, true, 400},
		{"playback success", `{"operation":"child.playback","outcome":"success","durationMs":1}`, nativeTraceparent, true, true, 400},
		{"unbounded duration", `{"operation":"child.feed","outcome":"success","durationMs":120001}`, nativeTraceparent, true, true, 400},
		{"missing duration", `{"operation":"child.feed","outcome":"failure"}`, nativeTraceparent, true, true, 400},
		{"trailing object", nativeChildEvent + "{}", nativeTraceparent, true, true, 400},
		{"oversized body", nativeChildEvent + strings.Repeat(" ", 513), nativeTraceparent, true, true, 400},
		{"invalid context", nativeChildEvent, "malformed", true, true, 400},
	} {
		t.Run(tc.name, func(t *testing.T) {
			var output bytes.Buffer
			s := nativeEventServer(tc.enabled, slog.New(slog.NewJSONHandler(&output, nil)))
			request := nativeEventRequest("/api/v1/child/client-events", tc.body)
			request.Header.Set("traceparent", tc.trace)
			if !tc.hasBearer {
				request.Header.Del("Authorization")
			}
			response := httptest.NewRecorder()
			s.handle(func(w http.ResponseWriter, r *http.Request) error {
				return s.handleChildClientEvent(w, r, auth.Child{})
			}).ServeHTTP(response, request)
			if response.Code != tc.want || strings.Contains(output.String(), "native.operation") ||
				strings.Contains(output.String(), "sentinel") || strings.Contains(response.Body.String(), "sentinel") {
				t.Fatalf("status = %d, want %d; response or logs contained unsafe data", response.Code, tc.want)
			}
		})
	}
}

func TestNativeEventRateCap(t *testing.T) {
	s := nativeEventServer(true, slog.New(slog.NewTextHandler(io.Discard, nil)))
	handler := s.handle(func(w http.ResponseWriter, r *http.Request) error {
		return s.handleParentClientEvent(w, r, auth.Parent{})
	})
	for range 120 {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, nativeEventRequest("/api/v1/parent/client-events", nativeParentEvent))
		if response.Code != http.StatusNoContent {
			t.Fatalf("allowed event status = %d, want 204", response.Code)
		}
	}
	response := httptest.NewRecorder()
	handler.ServeHTTP(response, nativeEventRequest("/api/v1/parent/client-events", nativeParentEvent))
	if response.Code != http.StatusTooManyRequests || response.Header().Get("Retry-After") != "60" {
		t.Fatalf("rate-limited response = %d %v", response.Code, response.Header())
	}
}

func nativeEventServer(enabled bool, logger *slog.Logger) *Server {
	cfg := config.Defaults()
	cfg.Server.NativeTelemetry = enabled
	return &Server{deps: Deps{Config: cfg, Logger: logger, Now: func() time.Time {
		return time.Date(2026, time.December, 23, 15, 30, 0, 0, time.UTC)
	}}}
}

func nativeEventRequest(endpoint, body string) *http.Request {
	request := httptest.NewRequest(http.MethodPost, endpoint, strings.NewReader(body))
	request.Header.Set("Authorization", "Bearer test-only")
	request.Header.Set("traceparent", nativeTraceparent)
	return request
}
