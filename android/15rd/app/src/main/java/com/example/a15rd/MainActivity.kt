package com.example.a15rd

import android.os.Bundle
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {
    // 위젯 객체 변수 선언
    // (4) lateinit: null 이 아닌 변수를 선언만 하고 onCreate 에서 나중에 초기화
    private lateinit var radioGroupGrade: RadioGroup
    private lateinit var chkAndroid: CheckBox
    private lateinit var chkWebApp: CheckBox
    private lateinit var chkJs: CheckBox
    private lateinit var chkPython: CheckBox
    private lateinit var chkAi: CheckBox
    private lateinit var btnSubmit: Button
    private lateinit var textResult: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // (5) XML 레이아웃을 이 액티비티의 화면으로 지정 (이후 findViewById 가능)
        setContentView(R.layout.activity_main)
        // 상태 표시줄·내비게이션 바에 화면이 가리지 않도록 여백 적용
        // XML 의 padding(20dp)을 먼저 기억해 두고 더함 (리스너는 여러 번 불릴 수 있어 매번 더하면 여백이 계속 커짐)
        val root = findViewById<LinearLayout>(R.id.main)
        val baseL = root.paddingLeft; val baseT = root.paddingTop; val baseR = root.paddingRight; val baseB = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(baseL + systemBars.left, baseT + systemBars.top, baseR + systemBars.right, baseB + systemBars.bottom)
            insets
        }

        // 위젯 객체 바인딩
        radioGroupGrade = findViewById(R.id.radioGroupGrade)
        chkAndroid = findViewById(R.id.chkAndroid)
        chkWebApp = findViewById(R.id.chkWebApp)
        chkJs = findViewById(R.id.chkJs)
        chkPython = findViewById(R.id.chkPython)
        chkAi = findViewById(R.id.chkAi)
        btnSubmit = findViewById(R.id.btnSubmit)
        textResult = findViewById(R.id.textResult)

        // 제출 버튼 클릭 이벤트 처리
        // (6) 클릭 리스너를 람다로 등록: 버튼을 누를 때마다 { } 안이 실행됨
        btnSubmit.setOnClickListener {
            // 학년 추출 (RadioGroup)
            // (7) 선택된 라디오 버튼의 ID, 아무것도 선택 안 했으면 -1
            val selectedRadioId = radioGroupGrade.checkedRadioButtonId
            val gradeText = if (selectedRadioId != -1) {
                findViewById<RadioButton>(selectedRadioId).text.toString()
            } else { "미선택" }

            // 관심 과목 선택 수집 (CheckBox)
            val selectedSubjects = mutableListOf<String>()
            // (8) isChecked 가 true 인 과목만 리스트에 추가
            if (chkAndroid.isChecked) selectedSubjects.add("안드로이드앱")
            if (chkWebApp.isChecked) selectedSubjects.add("웹앱")
            if (chkJs.isChecked) selectedSubjects.add("자바스크립트")
            if (chkPython.isChecked) selectedSubjects.add("파이썬")
            if (chkAi.isChecked) selectedSubjects.add("인공지능")

            // ★ 2개 이상 필수 선택 유효성 검사 (Validation Check) ★
            // (9) 학년(선택했으면 1개) + 과목 수가 2개 미만이면 경고 Toast 와 실패 문구 표시
            val selectedCount = selectedSubjects.size + (if (selectedRadioId != -1) 1 else 0)
            if (selectedCount < 2) {
                Toast.makeText(applicationContext, "⚠ 학년·과목을 합쳐 2개 이상 선택해 주세요!", Toast.LENGTH_SHORT).show()
                textResult.text = "⚠ 제출 실패: 학년·과목을 합쳐 최소 2개 이상 선택해야 합니다. (지금 ${selectedCount}개)"
                // (10) 람다만 빠져나가 아래 제출 성공 코드를 실행하지 않음
                return@setOnClickListener
            }

            // 제출 성공 시 최종 결과 출력
            val subjectText = selectedSubjects.joinToString(", ")
            textResult.text = "=== [제출 성공] ===\n• 학년: $gradeText\n• 과목: $subjectText"
            Toast.makeText(applicationContext, "설문이 제출되었습니다!", Toast.LENGTH_SHORT).show()
        }
    }
}
