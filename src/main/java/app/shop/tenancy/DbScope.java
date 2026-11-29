package app.shop.tenancy;

/** Bir veritabanı işleminin hangi bağlamda çalıştığı. RLS politikaları buna göre satır gösterir. */
public sealed interface DbScope {

    /** Bağlam yok: RLS altındaki tablolar hiç satır göstermez. */
    DbScope NONE = new None();

    /** Platform yöneticisi: yalnızca {@code tenant} ve {@code app_user}; iş verisi görünmez. */
    DbScope PLATFORM = new Platform();

    /** Bir dükkânın bağlamı: yalnızca o dükkânın satırları görünür. */
    record Tenant(long tenantId) implements DbScope {
    }

    record Platform() implements DbScope {
    }

    record None() implements DbScope {
    }

}
