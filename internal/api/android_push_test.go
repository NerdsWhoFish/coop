package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/nerdswhofish/coop/internal/auth"
)

func TestAndroidPushRegistrationRejectsInvalidRequests(t *testing.T) {
	s := &Server{deps: Deps{Logger: slog.New(slog.NewTextHandler(io.Discard, nil))}}
	for _, tc := range []struct {
		method, bearer, body string
		want                 int
	}{
		{http.MethodPut, "", `{"token":"fixture"}`, http.StatusUnauthorized},
		{http.MethodDelete, "", "", http.StatusUnauthorized},
		{http.MethodPut, "fixture", `{"token":""}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"with space"}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"é"}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"fixture","deviceId":"other"}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"fixture"}{}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"` + strings.Repeat("a", 4097) + `"}`, http.StatusBadRequest},
		{http.MethodPut, "fixture", `{"token":"fixture"}` + strings.Repeat(" ", 8192), http.StatusBadRequest},
	} {
		t.Run(tc.method+"/"+http.StatusText(tc.want), func(t *testing.T) {
			req := httptest.NewRequest(tc.method, "/api/v1/child/android-push-token", strings.NewReader(tc.body))
			req.AddCookie(&http.Cookie{Name: webSessionCookie, Value: "browser-session"})
			if tc.bearer != "" {
				req.Header.Set("Authorization", "Bearer "+tc.bearer)
			}
			handler := s.handle(func(w http.ResponseWriter, r *http.Request) error {
				if r.Method == http.MethodDelete {
					return s.handleDeleteAndroidPushToken(w, r, auth.Child{})
				}
				return s.handleSaveAndroidPushToken(w, r, auth.Child{})
			})
			response := httptest.NewRecorder()
			handler.ServeHTTP(response, req)
			if response.Code != tc.want || strings.Contains(response.Body.String(), "other") {
				t.Fatalf("status = %d, want %d (%s)", response.Code, tc.want, response.Body)
			}
		})
	}
}
