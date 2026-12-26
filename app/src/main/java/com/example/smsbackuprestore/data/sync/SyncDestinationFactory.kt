package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.auth.OAuthTokenStore
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.SyncDestinationType

object SyncDestinationFactory {

    fun create(
        config: DeltaSyncConfig,
        defaultEngine: AimCalendarSyncEngine? = null,
        oauthTokenStore: OAuthTokenStore? = null
    ): SyncDestination {
        return when (config.destinationType) {
            SyncDestinationType.AIM_HTTP -> {
                if (defaultEngine != null && config.secondaryServerUrl.isBlank()) {
                    AimHttpDestination(
                        primaryUrl = config.serverUrl,
                        secondaryUrl = "",
                        authToken = config.authToken,
                        cfAccessClientId = config.cfAccessClientId,
                        cfAccessClientSecret = config.cfAccessClientSecret,
                        primaryEngine = defaultEngine,
                        secondaryEngine = defaultEngine
                    )
                } else {
                    AimHttpDestination(
                        primaryUrl = config.serverUrl,
                        secondaryUrl = config.secondaryServerUrl,
                        authToken = config.authToken,
                        cfAccessClientId = config.cfAccessClientId,
                        cfAccessClientSecret = config.cfAccessClientSecret
                    )
                }
            }
            SyncDestinationType.WEBDAV -> WebDavDestination(
                baseUrl = config.webDavUrl,
                username = config.webDavUsername,
                passwordOrToken = config.webDavPassword,
                cfAccessClientId = config.cfAccessClientId,
                cfAccessClientSecret = config.cfAccessClientSecret
            )
            SyncDestinationType.S3 -> S3CompatibleDestination(
                endpointUrl = config.s3EndpointUrl,
                bucket = config.s3Bucket,
                region = config.s3Region,
                accessKeyId = config.s3AccessKeyId,
                secretAccessKey = config.s3SecretAccessKey,
                keyPrefix = config.s3KeyPrefix
            )
            SyncDestinationType.GOOGLE_DRIVE -> {
                val store = requireNotNull(oauthTokenStore) { "OAuthTokenStore required for Google Drive" }
                GoogleDriveDestination(
                    clientId = config.oauthClientId,
                    folderName = config.cloudFolderName,
                    tokenStore = store
                )
            }
            SyncDestinationType.DROPBOX -> {
                val store = requireNotNull(oauthTokenStore) { "OAuthTokenStore required for Dropbox" }
                DropboxDestination(
                    clientId = config.oauthClientId,
                    folderName = config.cloudFolderName,
                    tokenStore = store
                )
            }
            SyncDestinationType.ONEDRIVE -> {
                val store = requireNotNull(oauthTokenStore) { "OAuthTokenStore required for OneDrive" }
                OneDriveDestination(
                    clientId = config.oauthClientId,
                    folderName = config.cloudFolderName,
                    tokenStore = store
                )
            }
        }
    }
}
