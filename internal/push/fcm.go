package push

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"os"
	"time"

	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/codes"
	"go.opentelemetry.io/otel/trace"
	"golang.org/x/oauth2"
	"golang.org/x/oauth2/google"
)

const (
	fcmHost           = "fcm.googleapis.com"
	fcmScope          = "https://www.googleapis.com/auth/firebase.messaging"
	fcmAndroidPackage = "fish.nerdswhofish.coop.child"
	fcmHTTPTimeout    = 5 * time.Second
)

// FCM sends a generic request decision signal to Cooper Watch for Android.
type FCM struct {
	endpoint string
	tokens   oauth2.TokenSource
	client   *http.Client
}

// NewFCM reads a trusted deployment-owned service account file.
func NewFCM(projectID, credentialsFile string) (*FCM, error) {
	file, err := os.Open(credentialsFile)
	if err != nil {
		return nil, errors.New("opening COOP_FCM_CREDENTIALS_FILE failed")
	}
	defer func() { _ = file.Close() }()
	const maxCredentialsBytes = 32 << 10
	data, err := io.ReadAll(io.LimitReader(file, maxCredentialsBytes+1))
	if err != nil || len(data) > maxCredentialsBytes {
		return nil, errors.New("reading COOP_FCM_CREDENTIALS_FILE failed")
	}
	config, err := google.JWTConfigFromJSON(data, fcmScope)
	if err != nil || config.Email == "" || len(config.PrivateKey) == 0 {
		return nil, errors.New("COOP_FCM_CREDENTIALS_FILE must contain a Google service account key")
	}
	// The credential is scoped to Google's fixed OAuth endpoint.
	config.TokenURL = google.Endpoint.TokenURL
	client := &http.Client{
		Timeout: fcmHTTPTimeout,
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	authContext := context.WithValue(context.Background(), oauth2.HTTPClient, client)
	return &FCM{
		endpoint: "https://" + fcmHost + "/v1/projects/" + url.PathEscape(projectID) + "/messages:send",
		tokens:   config.TokenSource(authContext),
		client:   client,
	}, nil
}

// fcmFailure is a bounded provider result. Raw provider errors can include the
// registration token or submitted payload and must not reach telemetry.
type fcmFailure string

const (
	fcmOK          fcmFailure = ""
	fcmGone        fcmFailure = "unregistered"
	fcmAuth        fcmFailure = "authentication"
	fcmPermission  fcmFailure = "permission"
	fcmQuota       fcmFailure = "quota"
	fcmUnavailable fcmFailure = "unavailable"
	fcmRejected    fcmFailure = "rejected"
)

type fcmDecisionMessage struct {
	Message struct {
		Token   string            `json:"token"`
		Data    map[string]string `json:"data"`
		Android struct {
			Priority              string `json:"priority"`
			TTL                   string `json:"ttl"`
			RestrictedPackageName string `json:"restricted_package_name"`
		} `json:"android"`
	} `json:"message"`
}

func (f *FCM) sendDecision(ctx context.Context, registration string) (result fcmFailure) {
	ctx, span := otel.Tracer("coop/push").Start(ctx, "fcm.send",
		trace.WithSpanKind(trace.SpanKindClient),
		trace.WithAttributes(attribute.String("server.address", fcmHost)))
	defer func() {
		if result != fcmOK {
			span.SetAttributes(attribute.String("coop.push.result", string(result)))
			if result != fcmGone {
				span.SetStatus(codes.Error, string(result))
			}
		}
		span.End()
	}()

	if ctx.Err() != nil {
		return fcmUnavailable
	}
	token, err := f.tokens.Token()
	if err != nil {
		return fcmAuth
	}
	var payload fcmDecisionMessage
	payload.Message.Token = registration
	payload.Message.Data = map[string]string{"kind": KindRequestDecided}
	payload.Message.Android.Priority = "HIGH"
	payload.Message.Android.TTL = "300s"
	payload.Message.Android.RestrictedPackageName = fcmAndroidPackage
	body, err := json.Marshal(payload)
	if err != nil {
		return fcmRejected
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, f.endpoint, bytes.NewReader(body))
	if err != nil {
		return fcmRejected
	}
	token.SetAuthHeader(req)
	req.Header.Set("Content-Type", "application/json")
	resp, err := f.client.Do(req)
	if err != nil {
		return fcmUnavailable
	}
	defer func() { _ = resp.Body.Close() }()
	span.SetAttributes(attribute.Int("http.response.status_code", resp.StatusCode))
	switch {
	case resp.StatusCode == http.StatusOK:
		_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 8192))
		return fcmOK
	case resp.StatusCode == http.StatusNotFound && fcmTokenGone(resp.Body):
		return fcmGone
	case resp.StatusCode == http.StatusUnauthorized:
		return fcmAuth
	case resp.StatusCode == http.StatusForbidden:
		return fcmPermission
	case resp.StatusCode == http.StatusTooManyRequests:
		return fcmQuota
	case resp.StatusCode >= 500:
		return fcmUnavailable
	default:
		return fcmRejected
	}
}

func fcmTokenGone(body io.Reader) bool {
	var response struct {
		Error struct {
			Details []struct {
				Type string `json:"@type"`
				Code string `json:"errorCode"`
			} `json:"details"`
		} `json:"error"`
	}
	if err := json.NewDecoder(io.LimitReader(body, 8192)).Decode(&response); err != nil {
		return false
	}
	for _, detail := range response.Error.Details {
		if detail.Type == "type.googleapis.com/google.firebase.fcm.v1.FcmError" &&
			detail.Code == "UNREGISTERED" {
			return true
		}
	}
	return false
}
