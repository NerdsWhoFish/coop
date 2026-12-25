package push

import (
	"context"
	"log/slog"
	"sync"
	"time"

	"github.com/google/uuid"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/codes"
)

type androidTokenStore interface {
	ChildAndroidPushTokens(context.Context, uuid.UUID) ([]string, error)
	PruneAndroidPushTokens(context.Context, []string) error
}

// AndroidService handles Android decision delivery independently of APNs.
// A nil service leaves decision updates to foreground refresh.
type AndroidService struct {
	tokens androidTokenStore
	sender *FCM
	logger *slog.Logger
	wg     sync.WaitGroup
}

func NewAndroid(tokens androidTokenStore, sender *FCM, logger *slog.Logger) *AndroidService {
	if logger == nil {
		logger = slog.Default()
	}
	return &AndroidService{tokens: tokens, sender: sender, logger: logger}
}

// RequestDecided queues a signal for the child's active Android devices.
func (s *AndroidService) RequestDecided(parent context.Context, childID uuid.UUID) {
	if s == nil {
		return
	}
	s.wg.Go(func() {
		ctx, cancel := context.WithTimeout(context.WithoutCancel(parent), sendTimeout)
		defer cancel()
		ctx, span := otel.Tracer("coop/push").Start(ctx, "push.android.request_decided")
		defer span.End()

		tokens, err := s.tokens.ChildAndroidPushTokens(ctx, childID)
		if err != nil {
			span.SetStatus(codes.Error, "Android recipient lookup failed")
			s.logger.ErrorContext(ctx, "Android push recipient lookup failed")
			return
		}

		failed := make(map[fcmFailure]int)
		var gone []string
		for _, token := range tokens {
			if ctx.Err() != nil {
				failed[fcmUnavailable]++
				break
			}
			switch result := s.sender.sendDecision(ctx, token); result {
			case fcmOK:
			case fcmGone:
				gone = append(gone, token)
			default:
				failed[result]++
			}
		}
		if len(failed) != 0 {
			span.SetStatus(codes.Error, "Android push delivery failed")
			s.logger.WarnContext(ctx, "Android push delivery failed", "failures", failed)
		}
		if len(gone) != 0 {
			// A stalled send must not prevent removing already confirmed dead tokens.
			pruneCtx, cancelPrune := context.WithTimeout(context.WithoutCancel(ctx), 2*time.Second)
			defer cancelPrune()
			if err := s.tokens.PruneAndroidPushTokens(pruneCtx, gone); err != nil {
				span.SetStatus(codes.Error, "Android push pruning failed")
				s.logger.ErrorContext(pruneCtx, "Android push pruning failed")
			}
		}
	})
}

// Wait blocks until queued delivery attempts finish.
func (s *AndroidService) Wait() {
	if s != nil {
		s.wg.Wait()
	}
}
