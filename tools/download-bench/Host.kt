package webtor.app
object AppDns { val revision = kotlinx.coroutines.flow.MutableStateFlow(0L); fun onlineClient():okhttp3.OkHttpClient = error("inject") }
const val ONLINE_USER_AGENT="CineTor-test"
