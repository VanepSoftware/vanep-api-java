package br.com.vanep.featureflag.enums;

import org.togglz.core.Feature;

public enum FeatureFlag implements Feature {
  // Decided by the driver and stored in the contract: read ContractModel, not the flag.
  CONTRACT_SIGNATURE
}
