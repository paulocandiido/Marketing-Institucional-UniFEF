param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$directory=Join-Path (Split-Path -Parent $PSScriptRoot) '.local/instagram-format-tests'
New-Item -ItemType Directory -Path $directory -Force|Out-Null
$specifications=@(
    @{Name='story.jpg';Height=1920;Title='TESTE DE STORY';Detail='Imagem vertical 9:16'},
    @{Name='carousel-1.jpg';Height=1080;Title='CARROSSEL - 1 DE 2';Detail='Primeira imagem - ordem aprovada'},
    @{Name='carousel-2.jpg';Height=1080;Title='CARROSSEL - 2 DE 2';Detail='Segunda imagem - ordem aprovada'},
    @{Name='scheduled-post.jpg';Height=1080;Title='POST AGENDADO';Detail='Teste de envio no horario confirmado'}
)
foreach($spec in $specifications){
    $bitmap=[Drawing.Bitmap]::new(1080,$spec.Height,[Drawing.Imaging.PixelFormat]::Format24bppRgb)
    $canvas=[Drawing.Graphics]::FromImage($bitmap)
    $white=[Drawing.SolidBrush]::new([Drawing.Color]::White)
    $accent=[Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(117,178,255))
    $brand=[Drawing.Font]::new('Segoe UI',64,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
    $title=[Drawing.Font]::new('Segoe UI',48,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
    $body=[Drawing.Font]::new('Segoe UI',30,[Drawing.FontStyle]::Regular,[Drawing.GraphicsUnit]::Pixel)
    try{
        $canvas.Clear([Drawing.Color]::FromArgb(17,36,62))
        $canvas.TextRenderingHint=[Drawing.Text.TextRenderingHint]::AntiAliasGridFit
        $canvas.FillRectangle($accent,80,100,100,10)
        $canvas.DrawString('MKOperation',$brand,$white,[single]80,[single]170)
        $canvas.DrawString($spec.Title,$title,$accent,[single]80,[single]($spec.Height*0.43))
        $canvas.DrawString($spec.Detail,$body,$white,[single]80,[single]($spec.Height*0.43+90))
        $canvas.DrawString('AMBIENTE DE DESENVOLVIMENTO',$body,$white,[single]80,[single]($spec.Height-220))
        $canvas.DrawString('Sem dados pessoais ou institucionais.',$body,$white,[single]80,[single]($spec.Height-145))
        $bitmap.Save((Join-Path $directory $spec.Name),[Drawing.Imaging.ImageFormat]::Jpeg)
    }finally{foreach($resource in @($body,$title,$brand,$accent,$white,$canvas,$bitmap)){$resource.Dispose()}}
}
$sheet=[Drawing.Bitmap]::new(1280,800)
$graphics=[Drawing.Graphics]::FromImage($sheet)
try{
    $graphics.Clear([Drawing.Color]::FromArgb(229,235,244))
    $layouts=@(@{Name='story.jpg';X=20;Y=20;W=405;H=720},@{Name='carousel-1.jpg';X=445;Y=20;W=390;H=390},@{Name='carousel-2.jpg';X=855;Y=20;W=390;H=390},@{Name='scheduled-post.jpg';X=445;Y=430;W=340;H=340})
    foreach($layout in $layouts){
        $source=[Drawing.Image]::FromFile((Join-Path $directory $layout.Name))
        try{$graphics.DrawImage($source,[int]$layout.X,[int]$layout.Y,[int]$layout.W,[int]$layout.H)}finally{$source.Dispose()}
    }
    $sheet.Save((Join-Path $directory 'review.jpg'),[Drawing.Imaging.ImageFormat]::Jpeg)
}finally{$graphics.Dispose();$sheet.Dispose()}
Write-Output ('Imagens tecnicas e folha de revisao criadas em '+$directory+'. Nenhum upload ou envio foi executado.')
