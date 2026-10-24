package org.calcount.worker.client;

import org.calcount.worker.claude.ClaudeMealParser.Photo;

/** Downloads a photo through the client's own API; ClientRef.provider says which client that is. */
public interface PhotoFetcher {

    Photo fetch(String provider, String photoRef);
}
