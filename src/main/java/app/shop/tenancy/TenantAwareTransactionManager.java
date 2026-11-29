package app.shop.tenancy;

import java.sql.PreparedStatement;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;

import org.hibernate.Session;

import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Her işlemin başında geçerli bağlamı veritabanına bildirir; RLS politikaları bu
 * ayarlara bakar (bkz. V2 göçü).
 *
 * <p>Ayarlar işlem süresince geçerlidir ({@code set_config(..., true)}): işlem bitince
 * kendiliğinden silinir, havuzdaki bağlantıyla bir sonraki isteğe taşınmaz. Bağlam
 * yoksa ikisi de boş kurulur ve RLS altındaki tablolar hiç satır göstermez.
 */
public class TenantAwareTransactionManager extends JpaTransactionManager {

    private static final String SET_SCOPE_SQL =
            "select set_config('app.tenant_id', ?, true), set_config('app.platform', ?, true)";

    public TenantAwareTransactionManager(EntityManagerFactory entityManagerFactory) {
        super(entityManagerFactory);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        try {
            applyScope(TenantContext.current());
        } catch (RuntimeException | Error ex) {
            abortBegin(transaction);
            throw ex;
        }
    }

    private void applyScope(DbScope scope) {
        String tenantId = scope instanceof DbScope.Tenant tenant ? Long.toString(tenant.tenantId()) : "";
        String platform = scope instanceof DbScope.Platform ? "true" : "";
        currentEntityManager().unwrap(Session.class).doWork(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(SET_SCOPE_SQL)) {
                statement.setString(1, tenantId);
                statement.setString(2, platform);
                statement.execute();
            }
        });
    }

    /** Bağlam kurulamadıysa işlem bağlamsız sürmesin: geri al ve kaynakları bırak. */
    private void abortBegin(Object transaction) {
        try {
            EntityTransaction jpaTransaction = currentEntityManager().getTransaction();
            if (jpaTransaction.isActive()) {
                jpaTransaction.rollback();
            }
        } catch (RuntimeException ex) {
            logger.warn("Bağlamı kurulamayan işlem geri alınamadı", ex);
        } finally {
            doCleanupAfterCompletion(transaction);
        }
    }

    private EntityManager currentEntityManager() {
        EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager
                .getResource(obtainEntityManagerFactory());
        if (holder == null) {
            throw new IllegalStateException("İşleme bağlı EntityManager bulunamadı");
        }
        return holder.getEntityManager();
    }

}
