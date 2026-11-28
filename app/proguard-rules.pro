# Aplikasi hanya memakai framework Android, tidak perlu keep rule khusus.
# Hapus pemeriksaan null-parameter Kotlin agar dex lebih kecil.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
}
