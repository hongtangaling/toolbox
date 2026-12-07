plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.al.jmsearcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.al.jmsearcher"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // 仅用于 XML 主题（Theme.Material3.DayNight.NoActionBar）
    implementation(libs.material)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    // 网络类工具：HTTP 请求 + 远程截图加载
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    // 网页抓取：解析 HTML、提取正文与图片地址
    implementation(libs.jsoup)
    // EXIF 工具：读取照片元数据（GPS、相机、拍摄参数）
    implementation(libs.androidx.exifinterface)
    // MySQL 只读浏览器：使用兼容 Android 的 Connector/J 5.1
    implementation(libs.mysql.connector.java)
    // SSH 远程终端：mwiede 维护的 JSch，支持现代密钥交换与 RSA-SHA2
    implementation(libs.jsch)

    // 网络抓包：VpnService 内的用户态 TCP/IP 栈（gVisor）与 SOCKS5 转发
    implementation(libs.tun2socks)
    // HTTPS 解密（仅 Root 模式）：生成 CA 与按域名签发临时证书
    implementation(libs.bouncycastle.bcpkix)
    // 局域网文件分享：把访问链接渲染成二维码
    implementation(libs.zxing.core)
    // P2P 跨网传输：WebRTC DataChannel（STUN 打洞 + DTLS 加密）
    implementation(libs.webrtc.android)
    // P2P 配对：扫描对方生成的邀请/应答二维码
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    testImplementation(libs.junit)
    // local unit test 下 android.jar 里的 org.json 只是空壳，这里换成真实实现
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
}