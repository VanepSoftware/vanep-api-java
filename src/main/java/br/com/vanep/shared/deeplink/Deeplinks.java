package br.com.vanep.shared.deeplink;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

// The mobile app verifies every path under /deeplink (App Links, Universal Links), so links carry
// only opaque tokens or invite codes, never personal data.
@Component
public class Deeplinks {

  public static final String DATA_KEY = "deeplink";

  private final String root;

  public Deeplinks(@Value("${vanep.app.deeplink-base-url}") String baseUrl) {
    this.root = stripTrailingSlashes(baseUrl) + "/deeplink";
  }

  public String home() {
    return root + "/home";
  }

  public String familyInvite(String code) {
    return withToken("/convite/", code);
  }

  public String assistantInvite(String code) {
    return withToken("/convite-assistente/", code);
  }

  public String conversation(String conversationToken) {
    return withToken("/conversas/", conversationToken);
  }

  public String serviceRequest(String requestToken) {
    return withToken("/solicitacoes/", requestToken);
  }

  public String proposal(String proposalToken) {
    return withToken("/propostas/", proposalToken);
  }

  public String contract(String contractToken) {
    return withToken("/contratos/", contractToken);
  }

  public String driverStatus() {
    return root + "/motorista/cadastro";
  }

  public String driverDocuments() {
    return root + "/motorista/documentos";
  }

  String withToken(String path, String token) {
    return root + path + UriUtils.encodePathSegment(token, StandardCharsets.UTF_8);
  }

  static String stripTrailingSlashes(String url) {
    String stripped = url.strip();
    while (stripped.endsWith("/")) {
      stripped = stripped.substring(0, stripped.length() - 1);
    }
    return stripped;
  }
}
