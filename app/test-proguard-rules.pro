# Error Prone's compile-time annotation metadata references this JDK compiler
# enum. Android does not contain javac; this is not a runtime dependency.
# Scope the suppression to test R8 only. Leave application shrinking enabled.
-dontwarn javax.lang.model.element.Modifier
