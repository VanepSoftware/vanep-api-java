package br.com.vanep.featureflag.config;

import br.com.vanep.featureflag.enums.FeatureFlag;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.togglz.core.manager.EnumBasedFeatureProvider;
import org.togglz.core.repository.StateRepository;
import org.togglz.core.repository.jdbc.JDBCStateRepository;
import org.togglz.core.spi.FeatureProvider;
import org.togglz.core.user.UserProvider;

@Configuration
public class FeatureFlagConfig {

  static final String TABLE_NAME = "feature_flag";

  @Bean
  public FeatureProvider featureProvider() {
    return new EnumBasedFeatureProvider().addFeatureEnum(FeatureFlag.class);
  }

  @Bean
  public StateRepository featureFlagStateRepository(DataSource dataSource) {
    return JDBCStateRepository.newBuilder(dataSource)
        .tableName(TABLE_NAME)
        .createTable(false)
        .build();
  }

  @Bean
  public UserProvider featureFlagUserProvider() {
    return new CallerUidUserProvider();
  }
}
