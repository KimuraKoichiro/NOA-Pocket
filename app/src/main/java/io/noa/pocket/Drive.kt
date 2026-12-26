package io.noa.pocket

import java.io.*
import java.net.*
import org.json.JSONObject
import java.security.MessageDigest
import java.util.HexFormat

data class CloudFile(val id:String,val name:String,val bytes:Long)
class Drive(private val token:String){
    private val api="https://www.googleapis.com/drive/v3/files"
    private fun <T> request(url:String,upload:File?=null,name:String="",read:(InputStream)->T):T{
        val c=URL(url).openConnection() as HttpURLConnection
        try{
            c.instanceFollowRedirects=false
            c.connectTimeout=15000;c.readTimeout=30000
            c.setRequestProperty("Authorization","Bearer $token")
            if(upload!=null){
                val boundary=uid()
                val meta=JSONObject().put("name",name).put("parents",org.json.JSONArray().put("appDataFolder"))
                val prefix="--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray()
                val suffix="\r\n--$boundary--\r\n".toByteArray()
                c.requestMethod="POST";c.doOutput=true
                c.setRequestProperty("Content-Type","multipart/related; boundary=$boundary")
                c.setFixedLengthStreamingMode(prefix.size+upload.length()+suffix.size)
                c.outputStream.buffered().use{out->out.write(prefix);upload.inputStream().use{it.copyTo(out)};out.write(suffix)}
            }
            if(c.responseCode !in 200..299)throw IOException("Drive HTTP ${c.responseCode}")
            return c.inputStream.buffered().use(read)
        }finally{c.disconnect()}
    }
    fun list():List<CloudFile> = request("$api?spaces=appDataFolder&fields=files(id,name,size)&orderBy=createdTime%20desc&pageSize=100&q=trashed%3Dfalse"){stream->
        val files=JSONObject(stream.reader().readText()).getJSONArray("files")
        List(files.length()){i->val f=files.getJSONObject(i);CloudFile(f.getString("id"),f.getString("name"),f.optLong("size"))}
    }
    fun upload(file:File,name:String){
        request("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",file,name){it.readBytes()}
    }
    fun <T> get(file:CloudFile,read:(InputStream)->T):T{
        require(file.id.matches(Regex("[a-zA-Z0-9_-]+")))
        return request("$api/${file.id}?alt=media",read=read)
    }
    fun revoke(){
        val c=URL("https://oauth2.googleapis.com/revoke").openConnection() as HttpURLConnection
        try{
            c.instanceFollowRedirects=false;c.connectTimeout=15000;c.readTimeout=30000
            c.requestMethod="POST";c.doOutput=true
            c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            c.outputStream.use{it.write(("token="+URLEncoder.encode(token,"UTF-8")).toByteArray())}
            check(c.responseCode==200)
        }finally{c.disconnect()}
    }
}
