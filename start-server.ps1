$base = "D:\work\git\merge\code-stats-framework"
$cp = "$base\omni-bootstrap\target\classes;$base\omni-framework\target\classes;$base\omni-framework-extend\target\classes;$base\omni-business\target\classes;$base\omni-common\target\classes;" + (Get-Content "$base\cp.txt" -Raw)
& "C:\Program Files\Java\jdk-19\bin\java.exe" -cp $cp com.omni.Bootstrap
