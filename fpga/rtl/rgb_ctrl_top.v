// ============================================================
// rgb_ctrl_top.v
// RGB 控制顶层：灯效生成 + WS2812 驱动
// ============================================================
module rgb_ctrl_top #(
    parameter LED_NUM = 8
)(
    input  wire       clk,
    input  wire       rst_n,

    input  wire [4:0] mode,
    input  wire [4:0] color_sel,
    input  wire [7:0] custom_r,
    input  wire [7:0] custom_g,
    input  wire [7:0] custom_b,
    input  wire [7:0] brightness,
    input  wire [7:0] speed,
    input  wire       direction,
    input  wire       play_en,
    input  wire [7:0] music_level,
    input  wire       auto_en,
    input  wire [191:0] ext_rgb,

    output wire       ws2812_dout,
    output wire       frame_done,
    output wire       busy
);

    wire [LED_NUM*24-1:0] led_grb_raw;
    reg  [LED_NUM*24-1:0] led_grb;

    rgb_effect_gen #(.LED_NUM(LED_NUM)) u_effect_gen (
        .clk(clk), .rst_n(rst_n),
        .mode(mode), .color_sel(color_sel),
        .custom_r(custom_r), .custom_g(custom_g), .custom_b(custom_b),
        .brightness(brightness), .speed(speed),
        .direction(direction), .play_en(play_en),
        .music_level(music_level),
        .auto_en(auto_en), .ext_rgb(ext_rgb),
        .led_grb(led_grb_raw)
    );

    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) led_grb <= {LED_NUM*24{1'b0}};
        else        led_grb <= led_grb_raw;
    end

    ws2812_driver #(.LED_NUM(LED_NUM)) u_ws2812_driver (
        .clk(clk), .rst_n(rst_n),
        .led_grb(led_grb),
        .ws2812_dout(ws2812_dout),
        .frame_done(frame_done),
        .busy(busy)
    );

endmodule
