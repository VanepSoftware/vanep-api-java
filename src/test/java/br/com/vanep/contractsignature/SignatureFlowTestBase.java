package br.com.vanep.contractsignature;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandlerRegistry;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.job.service.JobService;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.service.ProposalAcceptanceService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.signature.gateway.FakeContractSignatureGateway;
import br.com.vanep.vehicle.model.VehicleModel;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

// A contract accepted by Ana and driven by Carlos, with signing on and a fake provider.
@SpringBootTest(
    properties = "vanep.signature.autentique.webhook-secrets=first-secret, second-secret")
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Import(SignatureFlowTestBase.FakeGatewayConfig.class)
public abstract class SignatureFlowTestBase {

  @TestConfiguration
  static class FakeGatewayConfig {
    @Bean
    @Primary
    FakeContractSignatureGateway fakeContractSignatureGateway() {
      return new FakeContractSignatureGateway();
    }
  }

  @Autowired protected FakeContractSignatureGateway gateway;
  @Autowired protected ContractRepository contracts;
  @Autowired protected ContractDocumentRepository documents;
  @Autowired protected JobRepository jobs;
  @Autowired protected JobService jobService;
  @Autowired protected JobHandlerRegistry handlers;
  @Autowired protected TransactionTemplate transaction;
  @Autowired protected JdbcTemplate jdbc;
  @Autowired protected FeatureFlagService featureFlags;
  @Autowired private ApplicationContext context;
  @Autowired private ProposalAcceptanceService proposals;

  protected JobWorker worker;
  protected ClientModel ana;
  protected DriverModel carlos;
  protected String contractToken;
  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private VehicleModel van;

  @BeforeEach
  void acceptContract() {
    gateway.reset();
    worker = new JobWorker(jobService, handlers, transaction, 50, Duration.ofMinutes(5));
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    proposalFixtures.publishContractTemplate();
    ana = createClient("Ana Souza", "ana@vanep.com", "11144477735");
    setSigningFlag(startsWithSigningOn(), null, null);
    contractToken = acceptContractOf(ana);
  }

  protected boolean startsWithSigningOn() {
    return true;
  }

  protected void setSigningFlag(
      boolean enabled, @Nullable Integer percentage, @Nullable List<String> userTokens) {
    featureFlags.updateSetting(
        FeatureFlag.CONTRACT_SIGNATURE.name(),
        new FeatureFlagSettingRequestDTO(enabled, percentage, userTokens),
        "admin-uid");
  }

  protected ClientModel createClient(String name, String email, String cpf) {
    return fixtures.createReadyClient(name, email, cpf);
  }

  protected String acceptContractOf(ClientModel client) {
    return proposals
        .accept(
            client.getUser().getToken(), sendProposalTo(client), new ProposalAcceptRequestDTO(true))
        .contractToken();
  }

  protected String sendProposalTo(ClientModel client) {
    DependentModel child =
        fixtures.createDependentGoingEveryWeekday(client, "Lucas", LocalDate.of(2016, 5, 4));
    String request = fixtures.sendRequest(client, carlos, child);
    return proposalFixtures.sendProposal(carlos, request, van, child);
  }

  protected void printDocument() {
    worker.runGeneralCycle();
  }

  protected void runDueJobs() {
    jdbc.update("update jobs set run_at = created_at");
    worker.runSignatureCycle();
    worker.runGeneralCycle();
  }

  protected void sendContract() {
    printDocument();
    runDueJobs();
  }

  // The provider has the document, but Vanep does not know its id.
  protected String sendContractLosingTheAnswer() {
    printDocument();
    gateway.loseNextCreateAnswer();
    runDueJobs();
    assertThat(findDocument().getSignatureProviderDocumentId()).isNull();
    return "fake-document-1";
  }

  protected void signBothOnlyAtTheProvider(String providerDocumentId, Instant signedAt) {
    gateway.sign(providerDocumentId, ana.getUser().getEmail(), signedAt);
    gateway.sign(providerDocumentId, carlos.getUser().getEmail(), signedAt);
  }

  protected void runJobsUntilGone(JobType type) {
    while (!findJobs(type).isEmpty()) {
      runDueJobs();
    }
  }

  protected List<JobModel> sendJobs() {
    return findJobs(JobType.SEND_CONTRACT_FOR_SIGNATURE);
  }

  protected List<JobModel> findJobs(JobType type) {
    return jobs.findAll().stream().filter(job -> job.getType().equals(type.name())).toList();
  }

  protected ContractDocumentModel findDocument() {
    return findDocument(contractToken);
  }

  protected ContractDocumentModel findDocument(String token) {
    ContractModel contract = contracts.findByToken(token).orElseThrow();
    return documents.findByContractId(contract.getId()).orElseThrow();
  }

  protected ContractStatus findStatus(String token) {
    return contracts.findByToken(token).orElseThrow().getStatus();
  }

  protected String findProviderId(String token) {
    return findDocument(token).getSignatureProviderDocumentId();
  }

  protected void signAsClient(Instant signedAt) {
    gateway.sign(findProviderId(contractToken), "ana@vanep.com", signedAt);
  }

  protected void signAsDriver(Instant signedAt) {
    gateway.sign(findProviderId(contractToken), "carlos@vanep.com", signedAt);
  }

  protected void moveContractTo(ContractStatus status) {
    jdbc.update("update contract set status = ? where token = ?", status.name(), contractToken);
  }
}
