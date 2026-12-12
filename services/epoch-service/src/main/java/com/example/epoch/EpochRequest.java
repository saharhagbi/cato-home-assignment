package com.example.epoch;

/** Request body of the epoch endpoint: {@code {"date": "2026-06-15T10:00:00Z"}}. */
record EpochRequest(String date) {}
