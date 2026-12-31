package cn.pxyb.mycontrol.ui.wiring

import android.app.Application
import cn.pxyb.mycontrol.data.MediaDownloadPreferences
import cn.pxyb.mycontrol.data.PersonalWorkspaceStore
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.canRunRequest
import cn.pxyb.mycontrol.ui.feature.agenda.AgendaStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.account.SchoolAccountStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.chaoxing.ChaoxingStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.energy.EnergyStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.grades.GradesStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.library.LibrarySeatStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.reservation.ReservationStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.water.WaterValveStateHolder
import cn.pxyb.mycontrol.ui.feature.media.MediaDownloadStateHolder
import cn.pxyb.mycontrol.ui.feature.study.StudyStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 校园与学生服务域的 StateHolder 组装（2026-12-31 从 AppViewModel 主体拆出）。
 *
 * 只做依赖装配，不含业务逻辑；跨域回调（强制重新登录、学校账号恢复后的
 * 联动刷新）由 AppViewModel 经构造参数传入。装配结果仍通过 AppViewModel 的
 * 同名访问器暴露，页面调用点保持不变。
 */
internal class CampusWiring(
    private val scope: CoroutineScope,
    private val application: Application,
    private val api: PlatformApi,
    private val sessionStore: SessionStore,
    personalStore: PersonalWorkspaceStore,
    private val mutableState: MutableStateFlow<AppUiState>,
    private val forceReauthentication: (String) -> Unit,
    onSchoolAccountRecovered: () -> Unit,
) {
    /**
     * 学校账号（统一身份认证）短信登录。
     *
     * 校园域任意请求返回 SCHOOL_ACCOUNT_REQUIRED 都会打开这个弹窗：用户留在当前页
     * 输入手机号与短信验证码就能恢复，不必再切到后台网页。平台会话失效仍然走
     * [forceReauthentication]，两者不能混用。
     */
    val schoolAccount = SchoolAccountStateHolder(
        scope,
        api.campus,
        onSessionExpired = forceReauthentication,
        onRecovered = onSchoolAccountRecovered,
        onMessage = { message -> mutableState.update { it.copy(message = message, error = null) } },
    )
    val schoolAccountState = schoolAccount.state

    /** 校园域共用：命中 SCHOOL_ACCOUNT_REQUIRED 时打开学校账号登录弹窗。 */
    val requestSchoolLogin: () -> Unit = { schoolAccount.requestLogin() }

    val campusData = CampusDataStateHolder(scope, api, forceReauthentication, requestSchoolLogin)

    val waterValves = WaterValveStateHolder(
        scope,
        api,
        canRun = { mutableState.value.canRunRequest() },
        onSessionExpired = forceReauthentication,
        onSchoolAccountRequired = requestSchoolLogin,
    )
    val waterValveState = waterValves.state

    val reservations = ReservationStateHolder(scope, api.campus, personalStore, forceReauthentication, requestSchoolLogin)
    val librarySeats = LibrarySeatStateHolder(scope, api.campus, forceReauthentication, requestSchoolLogin)
    val chaoxing = ChaoxingStateHolder(
        scope, api.campus.chaoxing,
        canRun = { mutableState.value.canRunRequest() },
        accountName = sessionStore::readActiveUsername,
        onSessionExpired = forceReauthentication,
        onSchoolAccountRequired = requestSchoolLogin,
    )
    // 网课/媒体下载按账号隔离下载记录，与超星等校园学习功能同域装配。
    val mediaDownload = MediaDownloadStateHolder(
        scope,
        MediaDownloadPreferences(application),
        api,
        account = { mutableState.value.user?.username ?: sessionStore.readActiveUsername() },
        onSessionExpired = forceReauthentication,
    )
    val mediaDownloadState = mediaDownload.state

    val agenda = AgendaStateHolder(scope, api.campus, forceReauthentication, requestSchoolLogin)
    val study = StudyStateHolder(scope, application, { mutableState.value.user?.username }, forceReauthentication)
    val energy = EnergyStateHolder(scope, application, api.campus, { mutableState.value.user?.username }, forceReauthentication, requestSchoolLogin)
    val grades = GradesStateHolder(scope, application, { mutableState.value.user?.username }, forceReauthentication, requestSchoolLogin)
}
