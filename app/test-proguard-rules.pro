# Error Prone annotations reference the desktop javac model. Only the test runner depends on them.
-dontwarn javax.lang.model.element.Modifier
-keep class com.uncharted.kinrill.DeviceDevnetTest { *; }
