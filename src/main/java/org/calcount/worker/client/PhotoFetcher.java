package org.calcount.worker.client;

import org.calcount.worker.claude.ClaudeMealParser.Photo;

/** Downloads a photo through the client's own API; ClientRef.provider says which client that is. */
public interface PhotoFetcher {

    /**
     * @param provider the request's client provider (e.g. telegram)
     * @param photoRef the provider's file reference
     * @return the image and its type, at most 5 MB
     * @throws PhotoUnavailableException a temporary failure (retried)
     * @throws PhotoRejectedException the photo cannot be used (not retried)
     */
    Photo fetch(String provider, String photoRef);
}
