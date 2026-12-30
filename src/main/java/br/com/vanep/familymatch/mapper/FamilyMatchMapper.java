package br.com.vanep.familymatch.mapper;

import br.com.vanep.familymatch.dto.FamilyMatchResponseDTO;
import br.com.vanep.familymatch.dto.FamilyMatchSummaryRow;
import br.com.vanep.shared.time.PersonAges;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

@Component
public class FamilyMatchMapper {

  public FamilyMatchResponseDTO toResponse(FamilyMatchSummaryRow row, LocalDate today) {
    return new FamilyMatchResponseDTO(
        row.token(),
        row.dependentToken(),
        row.dependentName(),
        PersonAges.ageOn(row.dependentBirthDate(), today),
        row.clientName());
  }
}
