## MODIFIED Requirements

### Requirement: Scheduling is always on and shuts down gracefully
The system SHALL enable scheduling regardless of any single task's switch, run scheduled tasks on a dedicated scheduler with 3 threads, give each scheduled task its own switch (the signature sweep shares the expiry sweep's), and wait up to the configured timeout for running tasks on shutdown.

#### Scenario: Sweep off, worker on
- **WHEN** `vanep.expiry-sweep.enabled` is false and `vanep.worker.enabled` is true
- **THEN** the worker and the replayer run, and neither the expiry sweep nor the signature sweep does

#### Scenario: Shutdown during a batch
- **WHEN** the application is stopped while jobs are running
- **THEN** no new cycle starts and the running jobs are given the timeout to finish

#### Scenario: Job outlives the timeout
- **WHEN** a job is still running when the shutdown timeout expires
- **THEN** it stays `PROCESSING` and is recovered by the lock-timeout rule after the next start
