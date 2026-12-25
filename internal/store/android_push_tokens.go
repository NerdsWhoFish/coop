package store

import (
	"context"
	"fmt"

	"github.com/google/uuid"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/codes"
	"gorm.io/gorm"
	"gorm.io/gorm/clause"
	"gorm.io/gorm/logger"
)

type androidPushToken struct {
	Token    string `gorm:"primaryKey"`
	DeviceID uuid.UUID
}

// SaveAndroidPushToken replaces any older registration for the device. The
// device row lock serializes registration and revocation so a late registration
// cannot reattach a token after revocation has removed it.
func (a *Accounts) SaveAndroidPushToken(ctx context.Context, deviceID uuid.UUID, token string) error {
	ctx, span := otel.Tracer("coop/store").Start(ctx, "store.android_push.register")
	defer span.End()

	// GORM's default query logger renders bound tokens.
	db := a.db.WithContext(ctx).Session(&gorm.Session{Logger: logger.Discard})
	err := db.Transaction(func(tx *gorm.DB) error {
		var device ChildDevice
		if err := tx.Select("id").Clauses(clause.Locking{Strength: "UPDATE"}).
			Take(&device, "id = ? AND revoked_at IS NULL", deviceID).Error; err != nil {
			return err
		}
		if err := tx.Where("device_id = ? AND token <> ?", deviceID, token).
			Delete(&androidPushToken{}).Error; err != nil {
			return err
		}
		return tx.Clauses(clause.OnConflict{
			Columns:   []clause.Column{{Name: "token"}},
			DoUpdates: clause.AssignmentColumns([]string{"device_id"}),
		}).Create(&androidPushToken{Token: token, DeviceID: deviceID}).Error
	})
	if err != nil {
		span.SetStatus(codes.Error, "Android registration failed")
	}
	return wrap(err, "saving Android push token")
}

// DeleteAndroidPushToken removes the current paired device's registration.
func (a *Accounts) DeleteAndroidPushToken(ctx context.Context, deviceID uuid.UUID) error {
	ctx, span := otel.Tracer("coop/store").Start(ctx, "store.android_push.unregister")
	defer span.End()
	err := deleteAndroidPushToken(a.db.WithContext(ctx), deviceID)
	if err != nil {
		span.SetStatus(codes.Error, "Android deregistration failed")
	}
	return err
}

func deleteAndroidPushToken(db *gorm.DB, deviceID uuid.UUID) error {
	err := db.Session(&gorm.Session{Logger: logger.Discard}).
		Where("device_id = ?", deviceID).Delete(&androidPushToken{}).Error
	return wrap(err, "deleting Android push token")
}

// ChildAndroidPushTokens finds Android registrations on active devices only.
func (a *Accounts) ChildAndroidPushTokens(ctx context.Context, childID uuid.UUID) ([]string, error) {
	ctx, span := otel.Tracer("coop/store").Start(ctx, "store.android_push.recipients")
	defer span.End()
	var tokens []string
	err := a.db.WithContext(ctx).Session(&gorm.Session{Logger: logger.Discard}).
		Model(&androidPushToken{}).
		Joins("JOIN child_device ON child_device.id = android_push_token.device_id").
		Where("child_device.child_id = ? AND child_device.revoked_at IS NULL", childID).
		Pluck("android_push_token.token", &tokens).Error
	if err != nil {
		span.SetStatus(codes.Error, "Android recipient lookup failed")
		return nil, fmt.Errorf("listing Android push tokens: %w", err)
	}
	return tokens, nil
}

// PruneAndroidPushTokens removes only the exact tokens FCM reported gone.
func (a *Accounts) PruneAndroidPushTokens(ctx context.Context, tokens []string) error {
	if len(tokens) == 0 {
		return nil
	}
	ctx, span := otel.Tracer("coop/store").Start(ctx, "store.android_push.prune")
	defer span.End()
	err := a.db.WithContext(ctx).Session(&gorm.Session{Logger: logger.Discard}).
		Where("token IN ?", tokens).Delete(&androidPushToken{}).Error
	if err != nil {
		span.SetStatus(codes.Error, "Android token pruning failed")
	}
	return wrap(err, "pruning Android push tokens")
}
