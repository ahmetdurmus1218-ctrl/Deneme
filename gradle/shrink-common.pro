# R8 (D149) throws away library code that nothing calls. Names stay as they are: an error report stays readable, and
# whatever looks a class up by its name still finds it.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,Exceptions,RuntimeVisible*Annotations,AnnotationDefault
-keepclasseswithmembers,includedescriptorclasses class * { native <methods>; }
