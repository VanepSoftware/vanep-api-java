package br.com.vanep.contracttemplate.model;

import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "contract_template")
@Getter
@Setter
public class ContractTemplateModel {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Enumerated(EnumType.STRING)
  @Column(name = "contract_type", nullable = false, length = 16, updatable = false)
  private ContractTemplateType contractType;

  @Column(nullable = false, updatable = false)
  private Integer version;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private ContractTemplateStatus status;

  @Column(name = "resource_path", nullable = false, updatable = false)
  private String resourcePath;

  @Column(name = "body_sha256", nullable = false, length = 64, updatable = false)
  private String bodySha256;

  @Column(name = "published_at", nullable = false, updatable = false)
  private Instant publishedAt;
}
