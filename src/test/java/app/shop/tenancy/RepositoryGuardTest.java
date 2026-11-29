package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Her depo arayüzü {@code @Transactional} olmalıdır. Spring Data'nın türetilmiş sorgu
 * yöntemleri ({@code findByPlate} gibi) kendiliğinden işlem açmaz; işlem dışında
 * çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden sessizce boş döner.
 */
class RepositoryGuardTest extends IntegrationTest {

    @Autowired
    ApplicationContext context;

    @Test
    void everyRepositoryInterface_isTransactional() {
        List<Class<?>> repositoryInterfaces = context.getBeansOfType(Repository.class).values().stream()
                .flatMap(bean -> Arrays.stream(bean.getClass().getInterfaces()))
                .filter(type -> type.getPackageName().startsWith("app.shop"))
                .distinct()
                .toList();

        assertThat(repositoryInterfaces).as("denetlenen depolar").hasSizeGreaterThanOrEqualTo(4);
        assertThat(repositoryInterfaces)
                .as("@Transactional eksik olan depo arayüzleri")
                .allMatch(type -> AnnotatedElementUtils.hasAnnotation(type, Transactional.class));
    }

}
