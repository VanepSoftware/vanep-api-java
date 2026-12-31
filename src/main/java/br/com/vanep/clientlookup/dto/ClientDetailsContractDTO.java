package br.com.vanep.clientlookup.dto;

import br.com.vanep.contract.enums.ContractSituation;
import java.time.LocalDate;
import java.util.List;

public record ClientDetailsContractDTO(
    String token,
    List<String> dependentNames,
    String driverToken,
    String driverName,
    LocalDate startsOn,
    LocalDate endsOn,
    ContractSituation situation) {}
