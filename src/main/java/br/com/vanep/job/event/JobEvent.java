package br.com.vanep.job.event;

import java.util.Map;

public sealed interface JobEvent {

  record GaveUp(
      String type, String token, Map<String, Object> payload, Throwable failure, boolean permanent)
      implements JobEvent {}
}
