CREATE TABLE android_push_token (
    token text PRIMARY KEY,
    device_id uuid NOT NULL UNIQUE REFERENCES child_device (id) ON DELETE CASCADE
);
