package edu.jefferson.spine.web;

import org.springframework.web.servlet.resource.ResourceUrlProvider;

/**
 * Resolves static asset paths through Spring's {@link ResourceUrlProvider} so JTE templates emit
 * content-hash fingerprinted URLs in {@code prod} and un-fingerprinted paths in {@code dev}.
 *
 * <p><strong>Data Provenance:</strong> Resolves local static classpath assets ({@code /css/**},
 * {@code /js/**}, {@code /fonts/**}).
 */
public class AssetUrlHelper {

    private final ResourceUrlProvider resourceUrlProvider;

    public AssetUrlHelper(ResourceUrlProvider resourceUrlProvider) {
        this.resourceUrlProvider = resourceUrlProvider;
    }

    /**
     * Resolves {@code path} to a fingerprinted URL when Spring's resource chain is enabled.
     *
     * @param path root-relative asset path (e.g., {@code "/css/app.css"})
     * @return resolved URL (e.g., {@code "/css/app-<md5>.css"} in {@code prod}, or {@code path})
     */
    public String url(String path) {
        String resolved = resourceUrlProvider.getForLookupPath(path);
        return resolved != null ? resolved : path;
    }
}
