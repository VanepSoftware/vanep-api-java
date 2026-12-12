package br.com.vanep.job.handler;

import br.com.vanep.job.enums.JobType;

public interface JobHandler<T> {

  JobType type();

  Class<T> payloadType();

  void perform(T payload);

  // Handlers that perform external I/O and manage their own short DB transactions override this
  // to avoid holding an idle JDBC connection across network calls.
  default boolean transactional() {
    return true;
  }
}
