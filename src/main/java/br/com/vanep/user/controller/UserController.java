package br.com.vanep.user.controller;

import br.com.vanep.user.dto.UserDetailResponseDTO;
import br.com.vanep.user.dto.UserSearchRequestDTO;
import br.com.vanep.user.dto.UserSummaryResponseDTO;
import br.com.vanep.user.service.UserLookupService;
import jakarta.validation.Valid;
import org.springframework.data.web.PagedModel;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {

  private final UserLookupService lookup;

  public UserController(UserLookupService lookup) {
    this.lookup = lookup;
  }

  // POST so the CPF, name and e-mail travel in the body, not in the URL or access logs.
  @PostMapping("/search")
  @PreAuthorize("hasAuthority('list_users')")
  public PagedModel<UserSummaryResponseDTO> search(
      @Valid @RequestBody UserSearchRequestDTO request) {
    return lookup.search(request);
  }

  @GetMapping("/{token}")
  @PreAuthorize("hasAuthority('show_user')")
  public UserDetailResponseDTO get(@PathVariable String token) {
    return lookup.findByToken(token);
  }
}
