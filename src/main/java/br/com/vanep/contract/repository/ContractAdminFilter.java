package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public record ContractAdminFilter(
    Set<ContractSituation> situations,
    boolean needsAction,
    @Nullable String text,
    @Nullable String driverToken,
    @Nullable Instant updatedFrom,
    @Nullable ContractDocumentStatus documentStatus) {

  public ContractAdminFilter {
    situations =
        situations.stream().filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
    text = blankToNull(text);
    driverToken = blankToNull(driverToken);
  }

  public static ContractAdminFilter none() {
    return new ContractAdminFilter(Set.of(), false, null, null, null, null);
  }

  public boolean hasStatusGroup() {
    return needsAction || !situations.isEmpty();
  }

  private static @Nullable String blankToNull(@Nullable String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
