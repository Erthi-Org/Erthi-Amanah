package com.erthi.amanah.ui.screens.settings

import com.erthi.amanah.ui.components.OrnamentalIcon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.erthi.amanah.ui.components.AndalusianCard
import com.erthi.amanah.ui.components.ErthiTopBar
import com.erthi.amanah.ui.theme.*

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = { ErthiTopBar(title = "الخصوصية", onBack = onBack) },
        containerColor = AndalusianBlue,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrivacyItem(
                icon = Icons.Default.PhoneAndroid,
                iconColor = SuccessGreenLight,
                title = "التخزين المحلي",
                body = "جميع بياناتك — الوصية، الأموال، الديون، الممتلكات، الوثائق والمستفيدون — محفوظة حصراً على هاتفك في وحدة التخزين الداخلية المحمية بنظام التشغيل. لا توجد قاعدة بيانات خارجية تخص إرثي.",
            )
            PrivacyItem(
                icon = Icons.Default.Lock,
                iconColor = RoyalGold,
                title = "التشفير المحلي",
                body = "كل الملفات الحساسة (الصوت والفيديو والوثائق) مشفرة بـ AES-256-GCM باستخدام Android Keystore. لا تُرسَل مفاتيح التشفير إلى أي خارج. الرمز السري مُجزَّأ بـ PBKDF2-HMAC-SHA256 مع ملح عشوائي ومحفوظ في DataStore.",
            )
            PrivacyItem(
                icon = Icons.Default.CloudUpload,
                iconColor = DigitalColor,
                title = "النسخ الاحتياطي المشفّر",
                body = "يمكنك حفظ نسخة مشفّرة في وجهة تختارها عبر منتقي ملفات Android. إذا اخترت مزوّدًا خارجيًا، فإنه يتعامل مع ملف النسخة وفق سياساته. احتفظ بعبارة مرور النسخة المحمولة منفصلة عنها.",
            )
            PrivacyItem(
                icon = Icons.Default.Wifi,
                iconColor = AssetsColor,
                title = "يعمل دون إنترنت",
                body = "تعمل الوظائف المحلية دون اتصال بالإنترنت. قد يحتاج مزوّد الملفات الذي تختاره إلى اتصال لإكمال النقل.",
            )
            PrivacyItem(
                icon = Icons.Default.VisibilityOff,
                iconColor = PurpleEnamelLight,
                title = "لا تتبع ولا إعلانات",
                body = "لا توجد تحليلات أو تتبع سلوك أو أدوات إعلانية في التطبيق. المشروع خيري مفتوح المصدر.",
            )
            PrivacyItem(
                icon = Icons.Default.Description,
                iconColor = WillColor,
                title = "الوصول إلى الوصية",
                body = "تبقى إعدادات المستفيدين تفضيلات محلية. إتاحة الوصية بعد الوفاة غير مفعّلة في هذا الإصدار.",
            )
        }
    }
}

@Composable
private fun PrivacyItem(icon: androidx.compose.ui.graphics.vector.ImageVector, iconColor: androidx.compose.ui.graphics.Color, title: String, body: String) {
    AndalusianCard(accentColor = iconColor) {
        Row(verticalAlignment = Alignment.Top) {
            OrnamentalIcon(icon, null, tint = iconColor, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
