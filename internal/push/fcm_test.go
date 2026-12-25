package push

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"reflect"
	"slices"
	"strings"
	"testing"

	"github.com/google/uuid"
	"golang.org/x/oauth2"
)

const fcmGoneBody = `{"error":{"message":"provider-sensitive-body","details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"UNREGISTERED"}]}}`

func TestFCMDecisionOnlySendsGenericData(t *testing.T) {
	provider := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost || r.URL.Path != "/v1/projects/test-project/messages:send" ||
			r.Header.Get("Authorization") != "Bearer fixture-oauth" || r.Header.Get("Content-Type") != "application/json" {
			t.Error("unexpected FCM method, path, or headers")
		}
		if r.Header.Get("traceparent") != "" || r.Header.Get("baggage") != "" {
			t.Error("coop trace context reached FCM")
		}
		var got, want map[string]any
		expected := `{"message":{"token":"fixture-device","data":{"kind":"request_decided"},"android":{"priority":"HIGH","ttl":"300s","restricted_package_name":"fish.nerdswhofish.coop.child"}}}`
		if err := json.Unmarshal([]byte(expected), &want); err != nil {
			t.Error(err)
		}
		if err := json.NewDecoder(r.Body).Decode(&got); err != nil || !reflect.DeepEqual(got, want) {
			t.Errorf("FCM payload mismatch: %v", err)
		}
		w.WriteHeader(http.StatusOK)
	}))
	t.Cleanup(provider.Close)
	sender := testFCM(provider)
	if got := sender.sendDecision(t.Context(), "fixture-device"); got != fcmOK {
		t.Fatalf("FCM send result = %q", got)
	}
}

type testAndroidRecipients struct {
	child  uuid.UUID
	pruned []string
}

func (f *testAndroidRecipients) ChildAndroidPushTokens(ctx context.Context, id uuid.UUID) ([]string, error) {
	f.child = id
	return []string{"fixture-device-dead", "fixture-device-missing", "fixture-device-retry"}, ctx.Err()
}

func (f *testAndroidRecipients) PruneAndroidPushTokens(_ context.Context, tokens []string) error {
	f.pruned = append(f.pruned, tokens...)
	return nil
}

func TestAndroidDeliveryPrunesOnlyConfirmedUnregisteredTokens(t *testing.T) {
	provider := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, err := io.ReadAll(r.Body)
		if err != nil {
			t.Error(err)
		}
		switch {
		case bytes.Contains(body, []byte(`"fixture-device-dead"`)):
			w.WriteHeader(http.StatusNotFound)
			_, _ = io.WriteString(w, fcmGoneBody)
		case bytes.Contains(body, []byte(`"fixture-device-missing"`)):
			w.WriteHeader(http.StatusNotFound)
			_, _ = io.WriteString(w, `{"error":{"message":"provider-sensitive-body"}}`)
		case bytes.Contains(body, []byte(`"fixture-device-retry"`)):
			w.WriteHeader(http.StatusServiceUnavailable)
		default:
			t.Error("unexpected device")
			w.WriteHeader(http.StatusBadRequest)
		}
	}))
	t.Cleanup(provider.Close)
	var output bytes.Buffer
	store := new(testAndroidRecipients)
	service := NewAndroid(store, testFCM(provider), slog.New(slog.NewJSONHandler(&output, nil)))
	childID := uuid.New()
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	service.RequestDecided(ctx, childID)
	service.Wait()
	if store.child != childID || !slices.Equal(store.pruned, []string{"fixture-device-dead"}) {
		t.Fatalf("decision sent for child %s, pruned %v", store.child, store.pruned)
	}
	got := output.String()
	if !strings.Contains(got, `"failures":{"rejected":1,"unavailable":1}`) ||
		strings.Contains(got, "provider-sensitive-body") || strings.Contains(got, "fixture-device") ||
		strings.Contains(got, childID.String()) || strings.Contains(got, "fixture-oauth") {
		t.Fatalf("unexpected delivery log: %s", got)
	}
}

func TestDisabledAndroidDelivery(t *testing.T) {
	var service *AndroidService
	service.RequestDecided(t.Context(), uuid.New())
	service.Wait()
}

func testFCM(provider *httptest.Server) *FCM {
	return &FCM{
		endpoint: provider.URL + "/v1/projects/test-project/messages:send",
		tokens:   oauth2.StaticTokenSource(&oauth2.Token{AccessToken: "fixture-oauth"}),
		client:   provider.Client(),
	}
}
