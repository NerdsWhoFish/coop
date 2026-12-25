package api

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"

	"github.com/nerdswhofish/coop/internal/auth"
	"github.com/nerdswhofish/coop/internal/store"
)

func (s *Server) handleSaveAndroidPushToken(w http.ResponseWriter, r *http.Request, c auth.Child) error {
	if auth.BearerToken(r.Header.Get("Authorization")) == "" {
		return unauthorized()
	}
	var body pushTokenBody
	decoder := json.NewDecoder(http.MaxBytesReader(w, r.Body, 8192))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(&body); err != nil || decoder.Decode(new(json.RawMessage)) != io.EOF ||
		!validAndroidPushToken(body.Token) {
		return badRequest("invalid Android push token")
	}
	if err := s.deps.Accounts.SaveAndroidPushToken(r.Context(), c.DeviceID, body.Token); err != nil {
		if errors.Is(err, store.ErrNotFound) {
			return unauthorized()
		}
		if requestCanceled(r.Context(), err) {
			return err
		}
		return errors.New("saving Android push token failed")
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

func validAndroidPushToken(token string) bool {
	if len(token) == 0 || len(token) > 4096 {
		return false
	}
	for _, c := range token {
		if c < '!' || c > '~' {
			return false
		}
	}
	return true
}

func (s *Server) handleDeleteAndroidPushToken(w http.ResponseWriter, r *http.Request, c auth.Child) error {
	if auth.BearerToken(r.Header.Get("Authorization")) == "" {
		return unauthorized()
	}
	if err := s.deps.Accounts.DeleteAndroidPushToken(r.Context(), c.DeviceID); err != nil {
		if requestCanceled(r.Context(), err) {
			return err
		}
		return errors.New("deleting Android push token failed")
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}
