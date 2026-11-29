package app.shop.tenancy;

import jakarta.persistence.EntityManagerFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
class TenancyConfig {

    /** Spring Boot'un varsayılan işlem yöneticisinin yerini alır. */
    @Bean
    PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory,
            ObjectProvider<TransactionManagerCustomizers> customizers) {
        TenantAwareTransactionManager transactionManager = new TenantAwareTransactionManager(entityManagerFactory);
        customizers.ifAvailable(available -> available.customize(transactionManager));
        return transactionManager;
    }

}
