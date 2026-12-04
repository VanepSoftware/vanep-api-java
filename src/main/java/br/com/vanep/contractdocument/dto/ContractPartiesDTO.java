package br.com.vanep.contractdocument.dto;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.model.UserModel;
import org.jspecify.annotations.Nullable;

// The registry rows of both parties, read once at generation; the license category may be
// missing.
public record ContractPartiesDTO(
    UserModel client,
    AddressModel clientAddress,
    DriverModel driver,
    AddressModel driverAddress,
    @Nullable String cnhCategory) {}
