package br.com.vanep.shared.deeplink;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DeeplinksTest {

  private final Deeplinks deeplinks = new Deeplinks("https://www.vanep.com.br");

  @Test
  void everyRouteLivesUnderTheDeeplinkPrefix() {
    assertThat(deeplinks.home()).isEqualTo("https://www.vanep.com.br/deeplink/home");
    assertThat(deeplinks.familyInvite("ABC123"))
        .isEqualTo("https://www.vanep.com.br/deeplink/convite/ABC123");
    assertThat(deeplinks.assistantInvite("XYZ789"))
        .isEqualTo("https://www.vanep.com.br/deeplink/convite-assistente/XYZ789");
    assertThat(deeplinks.conversation("conv-1"))
        .isEqualTo("https://www.vanep.com.br/deeplink/conversas/conv-1");
    assertThat(deeplinks.serviceRequest("req-1"))
        .isEqualTo("https://www.vanep.com.br/deeplink/solicitacoes/req-1");
    assertThat(deeplinks.proposal("prop-1"))
        .isEqualTo("https://www.vanep.com.br/deeplink/propostas/prop-1");
    assertThat(deeplinks.contract("contract-1"))
        .isEqualTo("https://www.vanep.com.br/deeplink/contratos/contract-1");
    assertThat(deeplinks.driverStatus())
        .isEqualTo("https://www.vanep.com.br/deeplink/motorista/cadastro");
    assertThat(deeplinks.driverDocuments())
        .isEqualTo("https://www.vanep.com.br/deeplink/motorista/documentos");
  }

  @Test
  void aBaseUrlWithTrailingSlashesNeverProducesADoubleSlash() {
    Deeplinks withSlash = new Deeplinks(" https://www.vanep.com.br// ");

    assertThat(withSlash.proposal("prop-1"))
        .isEqualTo("https://www.vanep.com.br/deeplink/propostas/prop-1");
  }

  @Test
  void aTokenIsEncodedAsASinglePathSegment() {
    assertThat(deeplinks.contract("a/b c?d"))
        .isEqualTo("https://www.vanep.com.br/deeplink/contratos/a%2Fb%20c%3Fd");
  }
}
