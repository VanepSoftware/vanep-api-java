package br.com.vanep.contractsignature.handler;

import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.signature.exception.SignatureProviderException;

abstract class SignatureProviderJobHandler<T> implements JobHandler<T> {

  abstract void callProvider(T payload);

  @Override
  public void perform(T payload) {
    try {
      callProvider(payload);
    } catch (SignatureProviderException failure) {
      if (failure.isPermanent()) {
        throw new PermanentJobFailureException(failure.getMessage(), failure);
      }
      throw failure;
    }
  }
}
