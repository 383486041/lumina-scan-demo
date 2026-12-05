package com.example.lumiscan.data.remote;

import android.content.Context;
import android.util.Log;

import com.example.lumiscan.BuildConfig;
import com.example.lumiscan.data.remote.api.AuthApi;
import com.example.lumiscan.data.remote.api.BannerApi;
import com.example.lumiscan.data.remote.api.ConvertApi;
import com.example.lumiscan.data.remote.api.DeviceApi;
import com.example.lumiscan.data.remote.api.DocumentApi;
import com.example.lumiscan.data.remote.api.ExportApi;
import com.example.lumiscan.data.remote.api.FeatureQuotaApi;
import com.example.lumiscan.data.remote.api.FeedbackApi;
import com.example.lumiscan.data.remote.api.FolderApi;
import com.example.lumiscan.data.remote.api.OssApi;
import com.example.lumiscan.data.remote.api.PaymentApi;
import com.example.lumiscan.data.remote.api.ScanApi;
import com.example.lumiscan.data.remote.api.SubscriptionApi;
import com.example.lumiscan.data.remote.api.UploadApi;
import com.example.lumiscan.data.remote.api.ActivityPopupApi;
import com.example.lumiscan.data.remote.api.AppUpdateApi;
import com.example.lumiscan.data.remote.api.IdPhotoApi;
import com.example.lumiscan.data.remote.api.UserApi;
import com.example.lumiscan.ui.word.api.WordPaginatedApi;
import com.example.lumiscan.util.DeviceInfoUtil;

import java.io.IOException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Retrofit网络请求客户端
 * API Base URL 从 configs.gradle 统一配置
 * 支持 Token 自动刷新
 */
public class RetrofitClient {

    // API base URL (从 BuildConfig 读取，统一在 configs.gradle 中配置)
    private static final String BASE_URL = BuildConfig.API_BASE_URL;

    // 证件照 AI 处理超时时间（秒）- 换装、美颜等需要较长处理时间
    private static final int ID_PHOTO_TIMEOUT_SECONDS = 120;
    private static final boolean ENABLE_VERBOSE_HTTP_DEBUG = BuildConfig.DEBUG;

    private static volatile RetrofitClient instance;
    private static Context appContext;
    private final Retrofit retrofit;
    private final Retrofit idPhotoRetrofit;  // 长超时的 Retrofit 实例，用于证件照 AI 处理

    /**
     * 初始化 RetrofitClient（在 Application 中调用）
     * @param context Application Context
     */
    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        appContext = context.getApplicationContext();
        if (instance != null) {
            instance = null;
        }
    }

    private RetrofitClient() {
        // 日志拦截器
        HttpLoggingInterceptor loggingInterceptor = new HttpLoggingInterceptor(new HttpLoggingInterceptor.Logger() {
            @Override
            public void log(String message) {
                Log.d("API_LOG", message);
            }
        });
        loggingInterceptor.setLevel(
                ENABLE_VERBOSE_HTTP_DEBUG ? HttpLoggingInterceptor.Level.BODY : HttpLoggingInterceptor.Level.NONE
        );

        // 自定义拦截器，用于调试
        Interceptor debugInterceptor = new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                Request request = chain.request();
                if (ENABLE_VERBOSE_HTTP_DEBUG) {
                    Log.d("API_DEBUG", "========== API Request ==========");
                    Log.d("API_DEBUG", "URL: " + request.url());
                    Log.d("API_DEBUG", "Method: " + request.method());
                    Log.d("API_DEBUG", "Headers: " + request.headers());
                }

                Response response = chain.proceed(request);
                if (ENABLE_VERBOSE_HTTP_DEBUG) {
                    Log.d("API_DEBUG", "Response Code: " + response.code());
                }

                if (ENABLE_VERBOSE_HTTP_DEBUG && appContext != null && response.body() != null) {
                    String url = request.url().toString();
                    if (url.contains("/word/paginated")) {
                        try {
                            String fileName = "word_paginated_" + System.currentTimeMillis() + ".json";
                            File logDir = new File(appContext.getExternalFilesDir(null), "api_logs");
                            if (!logDir.exists()) {
                                logDir.mkdirs();
                            }
                            File outFile = new File(logDir, fileName);
                            String bodyText = response.peekBody(5L * 1024 * 1024).string();
                            OutputStreamWriter writer = new OutputStreamWriter(
                                    new FileOutputStream(outFile),
                                    StandardCharsets.UTF_8
                            );
                            writer.write(bodyText);
                            writer.flush();
                            writer.close();
                            Log.d("API_DEBUG", "word/paginated 响应已保存: " + outFile.getAbsolutePath());
                        } catch (Exception e) {
                            Log.e("API_DEBUG", "保存 word/paginated 响应失败: " + e.getMessage(), e);
                        }
                    }
                }
                return response;
            }
        };

        Interceptor deviceHeaderInterceptor = createDeviceHeaderInterceptor();

        OkHttpClient.Builder clientBuilder = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS);

        clientBuilder.addInterceptor(deviceHeaderInterceptor);

        if (ENABLE_VERBOSE_HTTP_DEBUG) {
            clientBuilder.addInterceptor(debugInterceptor)
                    .addInterceptor(loggingInterceptor);
        }

        // 添加 Token 自动刷新认证器
        if (appContext != null) {
            clientBuilder.authenticator(new TokenAuthenticator(appContext));
            Log.d("RetrofitClient", "TokenAuthenticator 已启用");
        } else {
            Log.w("RetrofitClient", "appContext 为空，TokenAuthenticator 未启用，请在 Application.onCreate() 中调用 RetrofitClient.init()");
        }

        OkHttpClient okHttpClient = clientBuilder.build();

        // 配置Gson：不序列化null值，只发送非空字段
        // 这样当nickname=null时，请求体只包含{"avatar":"..."}
        Gson gson = new GsonBuilder()
                .setLenient()
                .create();

        retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();

        // 创建长超时的 OkHttpClient，用于证件照 AI 处理（换装、美颜等）
        OkHttpClient.Builder idPhotoClientBuilder = new OkHttpClient.Builder()
                .connectTimeout(ID_PHOTO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(ID_PHOTO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(ID_PHOTO_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        idPhotoClientBuilder.addInterceptor(deviceHeaderInterceptor);

        if (ENABLE_VERBOSE_HTTP_DEBUG) {
            idPhotoClientBuilder.addInterceptor(debugInterceptor)
                    .addInterceptor(loggingInterceptor);
        }

        if (appContext != null) {
            idPhotoClientBuilder.authenticator(new TokenAuthenticator(appContext));
        }

        OkHttpClient idPhotoOkHttpClient = idPhotoClientBuilder.build();

        idPhotoRetrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(idPhotoOkHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();
    }

    private static Interceptor createDeviceHeaderInterceptor() {
        return new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                Request.Builder requestBuilder = chain.request().newBuilder();
                if (appContext != null) {
                    Map<String, String> headers = DeviceInfoUtil.INSTANCE.getRequestHeaders(appContext);
                    for (Map.Entry<String, String> entry : headers.entrySet()) {
                        requestBuilder.header(entry.getKey(), entry.getValue());
                    }
                }
                return chain.proceed(requestBuilder.build());
            }
        };
    }

    public static RetrofitClient getInstance() {
        if (instance == null) {
            synchronized (RetrofitClient.class) {
                if (instance == null) {
                    instance = new RetrofitClient();
                }
            }
        }
        return instance;
    }

    public AuthApi getAuthApi() {
        return retrofit.create(AuthApi.class);
    }

    public ScanApi getScanApi() {
        return retrofit.create(ScanApi.class);
    }

    public DocumentApi getDocumentApi() {
        return retrofit.create(DocumentApi.class);
    }

    public OssApi getOssApi() {
        return retrofit.create(OssApi.class);
    }

    public UserApi getUserApi() {
        return retrofit.create(UserApi.class);
    }

    public ConvertApi getConvertApi() {
        return retrofit.create(ConvertApi.class);
    }

    public UploadApi getUploadApi() {
        return retrofit.create(UploadApi.class);
    }

    public FeedbackApi getFeedbackApi() {
        return retrofit.create(FeedbackApi.class);
    }

    public ExportApi getExportApi() {
        return retrofit.create(ExportApi.class);
    }

    public SubscriptionApi getSubscriptionApi() {
        return retrofit.create(SubscriptionApi.class);
    }

    public PaymentApi getPaymentApi() {
        return retrofit.create(PaymentApi.class);
    }

    public FolderApi getFolderApi() {
        return retrofit.create(FolderApi.class);
    }

    public WordPaginatedApi getWordPaginatedApi() {
        return retrofit.create(WordPaginatedApi.class);
    }

    public DeviceApi getDeviceApi() {
        return retrofit.create(DeviceApi.class);
    }

    public FeatureQuotaApi getFeatureQuotaApi() {
        return retrofit.create(FeatureQuotaApi.class);
    }

    public AppUpdateApi getAppUpdateApi() {
        return retrofit.create(AppUpdateApi.class);
    }

    public BannerApi getBannerApi() {
        return retrofit.create(BannerApi.class);
    }

    public ActivityPopupApi getActivityPopupApi() {
        return retrofit.create(ActivityPopupApi.class);
    }

    /**
     * 获取证件照 API（使用长超时，适合 AI 处理操作如换装、美颜等）
     */
    public IdPhotoApi getIdPhotoApi() {
        return idPhotoRetrofit.create(IdPhotoApi.class);
    }

    /**
     * 通用的 API 创建方法，用于 Kotlin 调用
     */
    public <T> T create(Class<T> service) {
        return retrofit.create(service);
    }
}
