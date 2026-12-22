package com.paulolevill.listen.mobile.ui.components

import coil3.annotation.InternalCoilApi
import coil3.util.FetcherServiceLoaderTarget
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ServiceLoader

/**
 * Verificação executável da descoberta automática do Coil 3 (B5/revisão):
 * o artefato coil-network-okhttp registra OkHttpNetworkFetcherServiceLoaderTarget
 * em META-INF/services, e o ServiceLoader do Coil (ServiceLoaderComponentRegistry)
 * o descobre ao criar qualquer ImageLoader — é o que permite carregar imagens
 * HTTPS em UserAvatar sem registro manual.
 *
 * Usa a API interna do Coil (FetcherServiceLoaderTarget) de forma proposital:
 * é exatamente o mecanismo de descoberta que se quer vigiar.
 */
@OptIn(InternalCoilApi::class)
class CoilNetworkFetcherDiscoveryTest {

    @Test
    fun okHttpNetworkFetcherIsDiscoveredByServiceLoader() {
        val targets = ServiceLoader
            .load(
                FetcherServiceLoaderTarget::class.java,
                FetcherServiceLoaderTarget::class.java.classLoader
            )
            .toList()

        assertTrue(
            "Coil deveria descobrir o NetworkFetcher do OkHttp via ServiceLoader",
            targets.any { target ->
                target::class.qualifiedName?.contains("OkHttp") == true
            }
        )
    }
}