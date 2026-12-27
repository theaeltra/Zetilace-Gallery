# JNI symbols are resolved by class and method name.
-keep class com.zetilace.gallery.core.NativeCore {
    native <methods>;
}

# Called by name from the native library.
-keepclassmembers class * implements com.zetilace.gallery.core.CardFiles {
    public int create(byte[]);
    public int rename(byte[], byte[]);
    public int remove(byte[]);
    public int createFolder(byte[]);
}
