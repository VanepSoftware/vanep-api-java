package br.com.vanep.contractsignature.enums;

// A provider that gives no answer is a SignatureProviderException, not a result.
public enum ReconciliationResult {
  UP_TO_DATE,
  DOCUMENT_MISSING,
  // Both parties signed a document whose creation answer never reached Vanep.
  LOST_DOCUMENT_SIGNED
}
