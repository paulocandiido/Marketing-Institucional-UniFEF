param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$outputDirectory=Join-Path $projectRoot '.local'
New-Item -ItemType Directory -Path $outputDirectory -Force|Out-Null
$outputPath=Join-Path $outputDirectory 'instagram-test-post.jpg'
Add-Type -AssemblyName System.Drawing
$bitmap=[Drawing.Bitmap]::new(1080,1080,[Drawing.Imaging.PixelFormat]::Format24bppRgb)
$canvas=[Drawing.Graphics]::FromImage($bitmap)
$white=[Drawing.SolidBrush]::new([Drawing.Color]::White)
$accent=[Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(117,178,255))
$muted=[Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(198,215,236))
$brand=[Drawing.Font]::new('Segoe UI',66,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
$title=[Drawing.Font]::new('Segoe UI',53,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
$body=[Drawing.Font]::new('Segoe UI',29,[Drawing.FontStyle]::Regular,[Drawing.GraphicsUnit]::Pixel)
try{
    $canvas.Clear([Drawing.Color]::FromArgb(17,36,62))
    $canvas.TextRenderingHint=[Drawing.Text.TextRenderingHint]::AntiAliasGridFit
    $canvas.FillRectangle($accent,88,96,100,10)
    $canvas.DrawString('MKOperation',$brand,$white,[single]88,[single]152)
    $canvas.DrawString('TESTE DE',$title,$white,[single]88,[single]392)
    $canvas.DrawString(('INTEGRA{0}{1}O' -f [char]0xC7,[char]0xC3),$title,$accent,[single]88,[single]460)
    $canvas.DrawString('Ambiente de desenvolvimento',$body,$muted,[single]88,[single]630)
    $canvas.DrawString(('Publica{0}{1}o para validar a API.' -f [char]0xE7,[char]0xE3),$body,$muted,[single]88,[single]680)
    $canvas.DrawString('Sem dados pessoais ou institucionais.',$body,$muted,[single]88,[single]928)
    $bitmap.Save($outputPath,[Drawing.Imaging.ImageFormat]::Jpeg)
}finally{
    foreach($item in @($body,$title,$brand,$muted,$accent,$white,$canvas,$bitmap)){$item.Dispose()}
}
Write-Output "Imagem de teste criada em: $outputPath"
