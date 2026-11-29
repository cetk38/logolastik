package app.shop.support;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;

import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

/** Testlerde Hibernate'in veritabanına gönderdiği SQL'i yakalar. */
@Component
public class SqlRecorder implements StatementInspector, HibernatePropertiesCustomizer {

    private final List<String> statements = new CopyOnWriteArrayList<>();
    private volatile boolean recording;

    @Override
    public String inspect(String sql) {
        if (recording) {
            statements.add(sql);
        }
        return sql;
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put(AvailableSettings.STATEMENT_INSPECTOR, this);
    }

    /** {@code action} çalışırken gönderilen SQL cümlelerini döndürür. */
    public List<String> record(Runnable action) {
        statements.clear();
        recording = true;
        try {
            action.run();
        } finally {
            recording = false;
        }
        return List.copyOf(statements);
    }

}
