package si.zya.grokwear;

import java.util.concurrent.TimeUnit;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;

/** Reuse idle connections across account, sign-in and voice requests. */
final class HttpClients {
    private HttpClients(){}
    static final OkHttpClient BASE=new OkHttpClient.Builder()
        .connectionPool(new ConnectionPool(4,2,TimeUnit.MINUTES))
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS)
        .writeTimeout(20,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
}
