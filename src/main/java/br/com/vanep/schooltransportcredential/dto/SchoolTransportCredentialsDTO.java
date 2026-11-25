package br.com.vanep.schooltransportcredential.dto;

import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

// inReview holds the failed requirements whose fix only waits for Vanep's review.
public record SchoolTransportCredentialsDTO(
    List<CredentialDTO> credentials,
    Set<CredentialRequirement> failed,
    Set<CredentialRequirement> inReview) {

  public boolean satisfied() {
    return failed.isEmpty();
  }

  public Set<CredentialRequirement> awaitingDriver() {
    Set<CredentialRequirement> awaiting = EnumSet.noneOf(CredentialRequirement.class);
    awaiting.addAll(failed);
    awaiting.removeAll(inReview);
    return awaiting;
  }
}
