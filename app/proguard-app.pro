# 忽略警告
#-ignorewarning

# 混淆保护自己项目的部分代码以及引用的第三方jar包
#-libraryjars libs/xxxxxxxxx.jar

# 不混淆这个包下的类
-keep class com.pianolog.android.http.api.** {
    <fields>;
}
-keep class com.pianolog.android.http.response.** {
    <fields>;
}
-keep class com.pianolog.android.http.model.** {
    <fields>;
}

# Word 分页编辑相关（Gson 反射需要字段名）
-keep class com.example.lumiscan.ui.word.model.** { *; }
-keep class com.example.lumiscan.ui.word.api.** { *; }
-keep class com.example.lumiscan.data.remote.dto.ApiResponse { *; }

# 混淆字典
-obfuscationdictionary ../dictionary_rules.txt
-classobfuscationdictionary ../dictionary_rules.txt
-packageobfuscationdictionary ../dictionary_rules.txt
