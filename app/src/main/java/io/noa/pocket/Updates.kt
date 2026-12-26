package io.noa.pocket

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.util.zip.ZipFile

data class Release(val tag:String,val notes:String,val apk:String,val url:String,val digest:String,val abi:String)
private fun fetch(address:String,limit:Int,progress:(Int)->Unit={}):ByteArray{
    require(address.startsWith("https://"))
    val c=URL(address).openConnection()
    c.connectTimeout=15000;c.readTimeout=30000
    c.setRequestProperty("User-Agent","NOA-Pocket/"+BuildConfig.VERSION_NAME)
    return c.getInputStream().use{input->
        val out=java.io.ByteArrayOutputStream()
        val buffer=ByteArray(65536)
        var percent=0
        while(true){
            val n=input.read(buffer)
            if(n<0)break
            require(out.size()+n<=limit)
            out.write(buffer,0,n)
            if(c.contentLengthLong>0){
                val current=(100L*out.size()/c.contentLengthLong).toInt()
                if(current!=percent){progress(current);percent=current}
            }
        }
        out.toByteArray()
    }
}
fun latest():Release?{
    val repo="KimuraKoichiro/NOA-Pocket"
    val json=JSONObject(fetch("https://api.github.com/repos/$repo/releases/latest",2000000).decodeToString())
    val tag=json.getString("tag_name").removePrefix("v")
    if((compareVersions(tag,BuildConfig.VERSION_NAME)?:error("Version"))<=0)return null
    val assets=json.getJSONArray("assets")
    val urls=(0 until assets.length()).map{assets.getJSONObject(it)}.associate{it.getString("name") to it.getString("browser_download_url")}
    fun link(file:String)=urls.getValue(file).also{require(it.startsWith("https://github.com/$repo/releases/download/"))}
    val abi=Build.SUPPORTED_ABIS.first{it=="arm64-v8a"||it=="x86_64"}
    val name=listOf(abi,"universal").map{"NOA-Pocket-$tag-$it.apk"}.first{it in urls}
    val hash=fetch(link("SHA256SUMS.txt"),64000).decodeToString().lines().first{it.endsWith("  $name")}.take(64)
    return Release(tag,json.optString("body"),name,link(name),hash,abi)
}
fun Context.download(r:Release,progress:(Int)->Unit):File{
    val path=cacheDir.resolve("updates").resolve("update.apk")
    val data=fetch(r.url,96000000,progress)
    require(data.sha()==r.digest){"SHA-256"}
    path.publish(data)
    ZipFile(path).use{check(it.getEntry("lib/${r.abi}/libnoa.so")!=null){"ABI"}}
    val flags=PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
    val old=packageManager.getPackageInfo(packageName,flags)
    val next=requireNotNull(packageManager.getPackageArchiveInfo(path.path,flags))
    require(next.packageName==packageName&&next.longVersionCode>old.longVersionCode&&next.versionName==r.tag)
    val signers=old.signingInfo!!.apkContentsSigners.toSet()
    require(signers.isNotEmpty()&&signers==next.signingInfo!!.apkContentsSigners.toSet()){"APK signature"}
    return path
}
