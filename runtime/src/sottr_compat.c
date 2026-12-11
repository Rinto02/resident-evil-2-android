/*
 * sottr_compat.c - Shadow of the Tomb Raider (Win64, DX11) compatibility exports.
 *
 * First-adaptation stubs generated from the SOTTR.exe import census
 * (38 MiB, 88,490 .pdata functions, 1,005 imports + 15 delay imports).
 * Offline/failure semantics only: EOS, NVIDIA Highlights/Ansel, XeSS,
 * Tobii and Bink report unavailable so the game takes its offline /
 * no-movie paths. These are NOT implementations; Bink video decode
 * remains open work (see SOTTR-ADAPTATION.md). EOS async calls queue a
 * failure completion delivered from EOS_Platform_Tick, like the real SDK.
 */
#define _GNU_SOURCE
#include "w64.h"
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

extern void w64_reg_default(const char *key, const char *name, uint32_t type,
                            const void *data, uint32_t size);

static void ret_zero_(CPU *c) { RET(0); }
static void ret_null_(CPU *c) { RET(0); }
static void ret_void_(CPU *c) { RETV(); }
static void ret_one_(CPU *c) { RET(1); }

/* ---- EOSSDK-Win64-Shipping.dll: offline stub ----
 * EOS_EResult: 0 = EOS_Success, 1 = EOS_NoConnection, 10 =
 * EOS_InvalidParameters (generic "not configured" failure; exact codes
 * unverified against the game), 16 = EOS_NoChange. */
static void eos_ok_(CPU *c) { RET(0); }
static void eos_init_(CPU *c) { w64_log("[sottr] EOS_Initialize -> failure (offline, no platform)"); RET(10); }
static void eos_create_(CPU *c) { w64_log("[sottr] EOS_Platform_Create -> NULL"); RET(0); }
static void eos_fail_(CPU *c) { RET(10); }
static void eos_tostring_(CPU *c) { static const char *s = "EOS_NotConfigured"; RET((uintptr_t)s); }
/* EOS_Success here means "restart via the Epic launcher, exit now";
 * EOS_NoChange means "already launched correctly, keep running". */
static void eos_no_restart_(CPU *c) { RET(16); }

/* Async completions: every EOS async entry registered below has the shape
 * (handle, options, clientData, completionDelegate) and its callback-info
 * struct starts { EOS_EResult ResultCode; void *ClientData; ... }. Queue a
 * failure completion and deliver it from EOS_Platform_Tick (the real SDK
 * never calls back synchronously), so a game waiting on the callback with
 * EOS enabled cannot hang forever. The rest of the info struct is zeroed,
 * which is the correct empty value for the id/count fields that follow. */
#define EOS_MAX_PENDING 64
static struct { uint64_t cb, client; } g_eos_pending[EOS_MAX_PENDING];
static int g_eos_npending;
static pthread_mutex_t g_eos_mu = PTHREAD_MUTEX_INITIALIZER;

static void eos_fire(CPU *c, uint64_t cb, uint64_t client)
{
    uint8_t info[128];
    memset(info, 0, sizeof info);
    uint32_t result = 1; /* EOS_NoConnection */
    memcpy(info, &result, 4);
    memcpy(info + 8, &client, 8);
    w64_call(c, cb, 1, (uint64_t)(uintptr_t)info);
}
static void eos_async_void_(CPU *c)
{
    uint64_t client = A(2), cb = A(3);
    if (cb < 0x10000) RETV(); /* no delegate: nothing to complete */
    pthread_mutex_lock(&g_eos_mu);
    if (g_eos_npending < EOS_MAX_PENDING) {
        g_eos_pending[g_eos_npending].cb = cb;
        g_eos_pending[g_eos_npending].client = client;
        g_eos_npending++;
        pthread_mutex_unlock(&g_eos_mu);
        RETV();
    }
    pthread_mutex_unlock(&g_eos_mu);
    w64_log("[sottr] EOS async queue full, completing inline");
    eos_fire(c, cb, client);
    RETV();
}
static void eos_tick_(CPU *c)
{
    for (int guard = 0; guard < EOS_MAX_PENDING * 4; guard++) { /* retry-queuing callbacks wait for the next Tick */
        pthread_mutex_lock(&g_eos_mu);
        if (!g_eos_npending) { pthread_mutex_unlock(&g_eos_mu); break; }
        uint64_t cb = g_eos_pending[0].cb, client = g_eos_pending[0].client;
        memmove(&g_eos_pending[0], &g_eos_pending[1],
                sizeof g_eos_pending[0] * (size_t)(--g_eos_npending));
        pthread_mutex_unlock(&g_eos_mu);
        eos_fire(c, cb, client); /* may queue more; loop drains those too */
    }
    RETV();
}
/* EOS_Lobby_CreateLobbySearch(handle, options, outHandle*) is synchronous,
 * not async: fail it and clear the out handle instead of queueing a
 * "callback" at whatever pointer happens to be in the 4th slot. */
static void eos_create_lobby_search_(CPU *c) { if (A(2)) wr64(A(2), 0); RET(10); }

/* ---- bink2w64.dll: no decoder yet; BinkOpen fails, movies are skipped ---- */
static void bink_open_(CPU *c) { w64_log("[sottr] BinkOpen stubbed (no Bink decoder)"); RET(0); }
static void bink_should_skip_(CPU *c) { RET(1); }

/* ---- AnselSDK64.dll (delay): report unavailable ---- */
static void ansel_available_(CPU *c) { RET(0); }

/* ---- D3DCOMPILER_43.dll ---- */
static void d3dcompiler_fail_(CPU *c) { RET(0x80004005ull); } /* E_FAIL */

#define R(dll, fn, impl) { dll, fn, impl }
static const w64_export_t sottr_compat_exports[] = {
    /* EOSSDK-Win64-Shipping.dll (107) */
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetUserInfoInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetLobbyInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetFriendsInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_Tick", eos_tick_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_PlayerAchievement_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_Create", eos_create_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Shutdown", eos_ok_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Initialize", eos_init_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Stats_Stat_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_ProductUserId_FromString", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_ProductUserId_ToString", eos_tostring_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetAchievementsInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_EResult_ToString", eos_tostring_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetStatsInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetLeaderboardsInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_CheckForLauncherAndRestart", eos_no_restart_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_QueryPlayerAchievements", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_UnlockAchievements", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_AddNotifyAchievementsUnlockedV2", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_RemoveNotifyAchievementsUnlocked", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Leaderboards_QueryLeaderboardRanks", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Leaderboards_QueryLeaderboardUserScores", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Stats_IngestStat", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Stats_QueryStats", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Stats_CopyStatByName", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Friends_QueryFriends", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_UserInfo_QueryUserInfo", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Logging_SetLogLevel", eos_ok_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Logging_SetCallback", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_EpicAccountId_ToString", eos_tostring_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Achievements_CopyPlayerAchievementByAchievementId", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_ProductUserId_IsValid", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_Attribute_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_GetLobbyOwner", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_CopyAttributeByKey", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_ByteArray_ToString", eos_tostring_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_EpicAccountId_IsValid", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Friends_GetFriendAtIndex", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Friends_GetFriendsCount", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_CopyProductUserExternalAccountByAccountType", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_GetExternalAccountMapping", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_QueryExternalAccountMappings", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_P2P_AcceptConnection", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_P2P_RemoveNotifyPeerConnectionRequest", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_P2P_AddNotifyPeerConnectionRequest", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_P2P_ReceivePacket", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_UserInfo_QueryUserInfoByExternalAccount", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetP2PInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetPresenceInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_PresenceModification_SetJoinInfo", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Presence_RemoveNotifyJoinGameAccepted", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Presence_AddNotifyJoinGameAccepted", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Presence_SetPresence", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Presence_CreatePresenceModification", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_PresenceModification_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_CopySearchResultByIndex", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_GetSearchResultCount", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_SetParameter", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_SetLobbyId", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_Find", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_GetMemberByIndex", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_GetMemberCount", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_CopyInfo", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyModification_AddAttribute", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyModification_SetInvitesAllowed", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyModification_SetMaxMembers", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyModification_SetPermissionLevel", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_CopyLobbyDetailsHandle", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_CopyLobbyDetailsHandleByInviteId", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_RemoveNotifyLobbyInviteAccepted", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_AddNotifyLobbyInviteAccepted", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_CreateLobbySearch", eos_create_lobby_search_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_SendInvite", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_RemoveNotifyLobbyMemberStatusReceived", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_AddNotifyLobbyMemberStatusReceived", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_UpdateLobby", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_UpdateLobbyModification", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_LeaveLobby", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_JoinLobby", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Lobby_CreateLobby", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_Info_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbySearch_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyDetails_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_LobbyModification_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_RemoveNotifyLoginStatusChanged", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_AddNotifyLoginStatusChanged", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_CopyUserAuthToken", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_GetLoginStatus", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_Login", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_UserInfo_CopyUserInfo", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetConnectInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Platform_GetAuthInterface", ret_null_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_RemoveNotifyLoginStatusChanged", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_AddNotifyLoginStatusChanged", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_RemoveNotifyAuthExpiration", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_AddNotifyAuthExpiration", ret_zero_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_CopyProductUserExternalAccountByIndex", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_GetProductUserExternalAccountCount", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_GetProductUserIdMapping", eos_fail_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_QueryProductUserIdMappings", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_CreateUser", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_Login", eos_async_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Connect_ExternalAccountInfo_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_UserInfo_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_Auth_Token_Release", ret_void_),
    R("EOSSDK-Win64-Shipping.dll", "EOS_P2P_SendPacket", eos_fail_),
    /* bink2w64.dll (19) */
    R("bink2w64.dll", "BinkSetMemory", ret_void_),
    R("bink2w64.dll", "BinkDoFrameAsyncWait", ret_zero_),
    R("bink2w64.dll", "BinkClose", ret_void_),
    R("bink2w64.dll", "BinkWait", ret_zero_),
    R("bink2w64.dll", "BinkNextFrame", ret_void_),
    R("bink2w64.dll", "BinkRequestStopAsyncThreadsMulti", ret_zero_),
    R("bink2w64.dll", "BinkDoFrameAsync", ret_zero_),
    R("bink2w64.dll", "BinkWaitStopAsyncThreadsMulti", ret_zero_),
    R("bink2w64.dll", "BinkSetSoundTrack", ret_void_),
    R("bink2w64.dll", "BinkSetSoundSystem", ret_zero_),
    R("bink2w64.dll", "BinkStartAsyncThread", ret_zero_),
    R("bink2w64.dll", "BinkGetFrameBuffersInfo", ret_zero_),
    R("bink2w64.dll", "BinkPause", ret_void_),
    R("bink2w64.dll", "BinkOpenDirectSound", ret_zero_),
    R("bink2w64.dll", "BinkOpen", bink_open_),
    R("bink2w64.dll", "BinkDoFrameAsyncMulti", ret_zero_),
    R("bink2w64.dll", "BinkGetRects", ret_zero_),
    R("bink2w64.dll", "BinkSetSpeakerVolumes", ret_void_),
    R("bink2w64.dll", "BinkShouldSkip", bink_should_skip_),
    /* GfeSDK.dll (13): NVIDIA Highlights unavailable */
    R("GfeSDK.dll", "NVGSDK_Highlights_GetNumberOfHighlightsAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Release", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Poll", ret_one_),
    R("GfeSDK.dll", "NVGSDK_RequestPermissionsAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_GetUILanguageAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_ConfigureAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_GetUserSettingsAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_OpenGroupAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_CloseGroupAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_SetScreenshotHighlightAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_SetVideoHighlightAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Highlights_OpenSummaryAsync", ret_one_),
    R("GfeSDK.dll", "NVGSDK_Create", ret_one_),
    /* AnselSDK64.dll delay imports (8) */
    R("AnselSDK64.dll", "?markBufferBind@ansel@@YAXW4BufferType@1@W4HintType@1@_K@Z", ret_void_),
    R("AnselSDK64.dll", "?markBufferFinished@ansel@@YAXW4BufferType@1@_K@Z", ret_void_),
    R("AnselSDK64.dll", "?startSession@ansel@@YAXXZ", ret_void_),
    R("AnselSDK64.dll", "?stopSession@ansel@@YAXXZ", ret_void_),
    R("AnselSDK64.dll", "?setConfiguration@ansel@@YA?AW4SetConfigurationStatus@1@AEBUConfiguration@1@@Z", ret_one_),
    R("AnselSDK64.dll", "?isAnselAvailable@ansel@@YA_NXZ", ansel_available_),
    R("AnselSDK64.dll", "?updateCamera@ansel@@YAXAEAUCamera@1@@Z", ret_void_),
    R("AnselSDK64.dll", "?rotationMatrixVectorsToQuaternion@ansel@@YAXAEBUVec3@nv@@00AEAUQuat@3@@Z", ret_void_),
    /* libxess.dll delay imports (7): D3D12-only, DX11 mode must not use it */
    R("libxess.dll", "xessGetInputResolution", ret_one_),
    R("libxess.dll", "xessDestroyContext", ret_one_),
    R("libxess.dll", "xessD3D12CreateContext", ret_one_),
    R("libxess.dll", "xessD3D12Init", ret_one_),
    R("libxess.dll", "xessD3D12Execute", ret_one_),
    R("libxess.dll", "xessStartDump", ret_one_),
    R("libxess.dll", "xessGetVersion", ret_one_),
    /* tobii_gameintegration_x64.dll (1): eye tracking unavailable */
    R("tobii_gameintegration_x64.dll", "GetApi", ret_null_),
    /* amd_ags_x64.dll: the one AGS entry engine compat does not register */
    R("amd_ags_x64.dll", "agsDriverExtensionsDX11_SetMaxAsyncCompileThreadCount", ret_one_),
    R("D3DCOMPILER_43.dll", "D3DGetInputSignatureBlob", d3dcompiler_fail_),
    R("UxTheme.dll", "EnableThemeDialogTexture", ret_zero_),
    { NULL, NULL, NULL }
};

__attribute__((constructor(104))) static void sottr_compat_init(void)
{
    w64_register(sottr_compat_exports);
    /* Skip the Nixxes launcher popup; force the DX11 path. */
    if (!getenv("W64_ARGS")) setenv("W64_ARGS", "-nolauncher", 1);
    if (!getenv("W64_WATCH")) setenv("W64_WATCH", "10", 1); /* hang diagnosis: thread dump every 10s */
    /* DX11 selection lives under the Eidos Montreal registry key (string
     * verified in SOTTR.exe). Value name is unverified: seed both the
     * plain and $-prefixed spellings seen in the binary, DWORD 0 = DX11. */
    static const uint32_t dx12_off = 0;
    w64_reg_default("hkcu\\software\\eidos montreal\\shadow of the tomb raider",
                    "DirectX12", 4 /* REG_DWORD */, &dx12_off, 4);
    w64_reg_default("hkcu\\software\\eidos montreal\\shadow of the tomb raider",
                    "$DIRECTX12", 4 /* REG_DWORD */, &dx12_off, 4);
    /* After the SetupDi HardwareID match the game opens
     * HKLM\SYSTEM\CurrentControlSet\Control\Class\{display-guid}\0000
     * (SPDRP_DRIVER) and reads DriverVersion (0x140fe2908-0x140fe2b33).
     * Seed it so that path succeeds instead of logging driver-info failure. */
    static const uint16_t drv_ver[] = {'3','2','.','0','.','1','5','.','0',0};
    static const uint16_t drv_desc[] = {'A','d','r','e','n','o',' ','(','T','M',')',' ','8','2','5',0};
    static const uint16_t drv_date[] = {'1','-','1','-','2','0','2','6',0};
    const char *cls = "hklm\\system\\currentcontrolset\\control\\class\\"
                      "{4d36e968-e325-11ce-bfc1-08002be10318}\\0000";
    w64_reg_default(cls, "DriverVersion", 1 /* REG_SZ */, drv_ver, sizeof drv_ver);
    w64_reg_default(cls, "DriverDesc", 1, drv_desc, sizeof drv_desc);
    w64_reg_default(cls, "DriverDate", 1, drv_date, sizeof drv_date);
}

