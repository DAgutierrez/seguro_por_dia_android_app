package com.example.myapplication

import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar

class PdfViewerActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_viewer)
        
        val pdfUrl = intent.getStringExtra("pdf_url")
        if (pdfUrl.isNullOrEmpty()) {
            Log.e("PdfViewerActivity", "No PDF URL provided")
            finish()
            return
        }
        
        // Setup toolbar
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener {
            finish()
        }
        supportActionBar?.title = "Póliza"
        
        // Setup WebView
        webView = findViewById(R.id.pdf_webview)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadWithOverviewMode = true
        webView.settings.useWideViewPort = true
        
        // Set WebViewClient to handle page navigation
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                Log.d("PdfViewerActivity", "PDF loaded: $url")
            }
            
            override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                super.onReceivedError(view, errorCode, description, failingUrl)
                Log.e("PdfViewerActivity", "Error loading PDF: $description")
            }
        }
        
        // Load PDF URL
        Log.d("PdfViewerActivity", "Loading PDF from URL: $pdfUrl")
        webView.loadUrl("https://docs.google.com/gview?embedded=true&url=$pdfUrl")
    }
    
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

