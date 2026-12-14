package br.com.vanep.assistant.controller;

import br.com.vanep.assistant.dto.AssistantInviteCreateRequestDTO;
import br.com.vanep.assistant.dto.AssistantInviteResponseDTO;
import br.com.vanep.assistant.dto.AssistantListItemResponseDTO;
import br.com.vanep.assistant.dto.AssistantMeSummaryResponseDTO;
import br.com.vanep.assistant.dto.AssistantPendingInviteDTO;
import br.com.vanep.assistant.dto.AssistantStudentResponseDTO;
import br.com.vanep.assistant.dto.AssistantVanResponseDTO;
import br.com.vanep.assistant.service.AssistantInviteService;
import br.com.vanep.assistant.service.AssistantLinkService;
import br.com.vanep.assistant.service.AssistantPhotoService;
import br.com.vanep.assistant.service.AssistantProfileService;
import br.com.vanep.assistant.service.AssistantVansService;
import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.media.web.MediaResponder;
import br.com.vanep.shared.enums.OperationShift;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/assistants")
public class AssistantController {

  private final AssistantInviteService inviteService;
  private final AssistantLinkService linkService;
  private final AssistantProfileService profileService;
  private final AssistantPhotoService photoService;
  private final MediaResponder mediaResponder;
  private final AssistantVansService vansService;

  public AssistantController(
      AssistantInviteService inviteService,
      AssistantLinkService linkService,
      AssistantProfileService profileService,
      AssistantPhotoService photoService,
      MediaResponder mediaResponder,
      AssistantVansService vansService) {
    this.vansService = vansService;
    this.photoService = photoService;
    this.mediaResponder = mediaResponder;
    this.inviteService = inviteService;
    this.linkService = linkService;
    this.profileService = profileService;
  }

  @GetMapping("/me")
  @PreAuthorize("isAuthenticated()")
  public AssistantMeSummaryResponseDTO getMe(Authentication authentication) {
    return profileService.getProfile(SecurityHelper.requireCallerUid(authentication));
  }

  @GetMapping("/me/invite")
  @PreAuthorize("isAuthenticated()")
  public AssistantPendingInviteDTO getPendingInvite(Authentication authentication) {
    return inviteService.getPendingInvite(SecurityHelper.requireCallerUid(authentication));
  }

  @GetMapping("/me/vans")
  @PreAuthorize("isAuthenticated()")
  public List<AssistantVanResponseDTO> myVans(Authentication authentication) {
    return vansService.listMine(SecurityHelper.requireCallerUid(authentication));
  }

  @GetMapping("/me/vans/{vehicleToken}/students")
  @PreAuthorize("isAuthenticated()")
  public List<AssistantStudentResponseDTO> myStudents(
      @PathVariable String vehicleToken,
      @RequestParam OperationShift shift,
      Authentication authentication) {
    return vansService.listStudents(
        SecurityHelper.requireCallerUid(authentication), vehicleToken, shift);
  }

  @PostMapping("/me/invite/accept")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("isAuthenticated()")
  public void acceptPendingInvite(Authentication authentication) {
    inviteService.acceptPendingInvite(SecurityHelper.requireCallerUid(authentication));
  }

  @PostMapping("/me/invite/reject")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("isAuthenticated()")
  public void rejectPendingInvite(Authentication authentication) {
    inviteService.rejectPendingInvite(SecurityHelper.requireCallerUid(authentication));
  }

  @PostMapping("/me/revoke")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("isAuthenticated()")
  public void revokeSelf(Authentication authentication) {
    linkService.revokeSelf(SecurityHelper.requireCallerUid(authentication));
  }

  @PostMapping("/invites")
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("hasAuthority('create_assistant_invite')")
  public AssistantInviteResponseDTO createInvite(
      @Valid @RequestBody AssistantInviteCreateRequestDTO request,
      @AuthenticationPrincipal Jwt jwt) {
    return inviteService.createInvite(SecurityHelper.requireSubject(jwt), request);
  }

  @DeleteMapping("/invites/{token}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize(
      "hasAuthority('cancel_assistant_invite') and @assistantSecurity.ownsInvite(#token, authentication)")
  public void cancelInvite(@PathVariable String token, @AuthenticationPrincipal Jwt jwt) {
    inviteService.cancelInvite(SecurityHelper.requireSubject(jwt), token);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('list_assistants')")
  public List<AssistantListItemResponseDTO> list(@AuthenticationPrincipal Jwt jwt) {
    return linkService.listForDriver(SecurityHelper.requireSubject(jwt));
  }

  @PostMapping("/{token}/pause")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize(
      "hasAuthority('pause_assistant') and @assistantSecurity.isDriverOfAssistant(#token, authentication)")
  public void pause(@PathVariable String token, @AuthenticationPrincipal Jwt jwt) {
    linkService.pause(SecurityHelper.requireSubject(jwt), token);
  }

  @PostMapping("/{token}/resume")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize(
      "hasAuthority('resume_assistant') and @assistantSecurity.isDriverOfAssistant(#token, authentication)")
  public void resume(@PathVariable String token, @AuthenticationPrincipal Jwt jwt) {
    linkService.resume(SecurityHelper.requireSubject(jwt), token);
  }

  @PostMapping("/{token}/revoke")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize(
      "hasAuthority('revoke_assistant') and @assistantSecurity.isDriverOfAssistant(#token, authentication)")
  public void revokeByDriver(@PathVariable String token, @AuthenticationPrincipal Jwt jwt) {
    linkService.revokeByDriver(SecurityHelper.requireSubject(jwt), token);
  }

  @PostMapping(value = "/{token}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@sec.isAssistantParty(#token, authentication)")
  public void uploadPhoto(@PathVariable String token, @RequestPart("file") MultipartFile file) {
    photoService.replace(token, file);
  }

  @GetMapping("/{token}/photo")
  @PreAuthorize("@sec.isAssistantParty(#token, authentication)")
  public ResponseEntity<InputStreamResource> downloadPhoto(
      @PathVariable String token, @RequestParam(name = "v", required = false) String version) {
    return mediaResponder.respond(photoService.requirePhoto(token), version);
  }
}
