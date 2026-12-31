package br.gus.playerm3u;

import android.content.Context;
import com.google.android.gms.cast.framework.CastOptions;
import com.google.android.gms.cast.framework.OptionsProvider;
import com.google.android.gms.cast.framework.SessionProvider;
import com.google.android.gms.cast.framework.media.CastMediaOptions;
import java.util.List;

/** v3.9 Chromecast: Default Media Receiver (CC1AD845) — sem registro
 *  no Cast Developer Console. Receiver customizado exigiria cadastro
 *  pago e app ID próprio; o padrão toca HLS/MP4 e mostra título/capa. */
public class CastOptionsProvider implements OptionsProvider {
    @Override public CastOptions getCastOptions(Context context) {
        return new CastOptions.Builder()
                .setReceiverApplicationId("CC1AD845")
                .setCastMediaOptions(new CastMediaOptions.Builder().build())
                .build();
    }
    @Override public List<SessionProvider> getAdditionalSessionProviders(Context context) {
        return null;
    }
}
