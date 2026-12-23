package ai.reverse.domain;

import java.time.Instant;
import java.util.UUID;

public record Project(UUID id, String name, String mode, String modelDataConsent, Instant createdAt) {}
