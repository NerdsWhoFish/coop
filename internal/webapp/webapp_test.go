package webapp

import (
	"encoding/json"
	"fmt"
	"image/png"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestHandlerServesInstallableWebApp(t *testing.T) {
	handler := Handler()
	get := func(path string) *httptest.ResponseRecorder {
		t.Helper()
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, httptest.NewRequest(http.MethodGet, path, nil))
		if response.Code != http.StatusOK {
			t.Fatalf("GET %s = %d, want 200", path, response.Code)
		}
		return response
	}

	const manifestPath = "/manifest.json"
	for _, path := range []string{"/", "/watch/video-id"} {
		if !strings.Contains(get(path).Body.String(), `rel="manifest" href="`+manifestPath+`"`) {
			t.Errorf("GET %s does not link to the app manifest", path)
		}
	}

	response := get(manifestPath)
	if contentType := response.Header().Get("Content-Type"); contentType != "application/json" {
		t.Errorf("manifest Content-Type = %q, want application/json", contentType)
	}
	var manifest struct {
		ID       string
		Name     string
		StartURL string `json:"start_url"`
		Scope    string
		Display  string
		Icons    []struct {
			Src   string
			Sizes string
		}
	}
	if err := json.NewDecoder(response.Body).Decode(&manifest); err != nil {
		t.Fatalf("decode app manifest: %v", err)
	}
	if manifest.ID != "/" || manifest.Name != "Cooper Watch" || manifest.StartURL != "/" || manifest.Scope != "/" || manifest.Display != "standalone" {
		t.Errorf("unexpected install metadata: %+v", manifest)
	}

	sizes := make(map[string]bool)
	for _, icon := range manifest.Icons {
		image, err := png.DecodeConfig(get(icon.Src).Body)
		if err != nil {
			t.Fatalf("decode icon %s: %v", icon.Src, err)
		}
		actualSize := fmt.Sprintf("%dx%d", image.Width, image.Height)
		if icon.Sizes != actualSize {
			t.Errorf("icon %s declares %s, actual size is %s", icon.Src, icon.Sizes, actualSize)
		}
		sizes[actualSize] = true
	}
	for _, required := range []string{"192x192", "512x512"} {
		if !sizes[required] {
			t.Errorf("missing %s app icon", required)
		}
	}
}

func TestHandlerServesAssetsAndFallsBackToSPA(t *testing.T) {
	handler := Handler()

	for _, path := range []string{"/", "/watch/video-id", "/channel/channel-id"} {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, httptest.NewRequest(http.MethodGet, path, nil))
		if response.Code != http.StatusOK || !strings.Contains(response.Body.String(), "Cooper Watch") {
			t.Errorf("GET %s = %d, body %q", path, response.Code, response.Body.String())
		}
	}
}

func TestHandlerDoesNotMaskMissingAPIRoutes(t *testing.T) {
	response := httptest.NewRecorder()
	Handler().ServeHTTP(response, httptest.NewRequest(http.MethodGet, "/api/v1/nope", nil))
	if response.Code != http.StatusNotFound {
		t.Fatalf("missing API status = %d, want 404", response.Code)
	}
}

// The retired installer must 404 rather than fall through to the SPA. A client
// too old to know it moved reads a 200 of anything as a usable answer, and the
// application page decodes as neither a release nor an error.
func TestHandlerDoesNotAnswerTheRetiredInstaller(t *testing.T) {
	handler := Handler()

	for _, path := range []string{
		"/install/",
		"/install/releases/parent.json",
		"/install/apps/CooperTheCop.ipa",
	} {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, httptest.NewRequest(http.MethodGet, path, nil))
		if response.Code != http.StatusNotFound {
			t.Errorf("GET %s = %d, want 404", path, response.Code)
		}
	}
}
