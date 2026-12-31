package br.com.vanep.job.enums;

/** Each queue has its own worker cycle, so a slow provider only holds back its own jobs. */
public enum JobQueue {
  GENERAL,
  SIGNATURE
}
