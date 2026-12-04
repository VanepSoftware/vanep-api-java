package br.com.vanep.clientday.dto;

import org.jspecify.annotations.Nullable;

/** A child of the client who rides this van today. */
public record ClientDayRiderDTO(@Nullable String dependentToken, String name) {}
