# Stock media providers

Official API integrations are available for Pexels, Pixabay and Freesound.

- Pexels: stock photo and MP4 video search.
- Pixabay: stock photo and MP4 video search.
- Freesound: audio search and downloads filtered to CC0/public-domain recordings only; CC BY-NC and unknown licences are excluded from the results.
- Provider-specific licence identifiers, creator, source page, attribution and restrictions are retained.
- API keys are entered in Online Asset Library → API keys and encrypted using AES-GCM with an Android Keystore key. The Freesound download token is not persisted in queued download metadata.
- Automatic scene image matching can use provider photos when the relevant key is configured.
- Video results can be downloaded through Android DownloadManager and imported into the existing video asset workflow.

Official key portals:
- https://www.pexels.com/api/
- https://pixabay.com/api/docs/
- https://freesound.org/apiv2/apply

Pexels and Pixabay provider licences are not CC0. Freesound results are restricted to CC0 recordings for the sound-use policy. Review current provider terms and third-party rights before publication. Requests use official APIs; the app does not scrape provider websites.
