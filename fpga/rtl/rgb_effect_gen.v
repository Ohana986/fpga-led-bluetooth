// ============================================================
// rgb_effect_gen.v
// Generate the WS2812 GRB buffer for modes 0..17, and display
// app-computed true-color pixels in mode 19.
//
// Color commands never change mode. External pixel frames only update
// ext_rgb; mode 19 must be selected explicitly with C_MODE.
//
// ext_rgb byte order per LED:
//   [i*24 +: 8]      R
//   [i*24+8 +: 8]    G
//   [i*24+16 +: 8]   B
// ============================================================
module rgb_effect_gen #(
    parameter LED_NUM = 8
)(
    input  wire                  clk,
    input  wire                  rst_n,

    input  wire [4:0]            mode,
    input  wire [4:0]            color_sel,
    input  wire [7:0]            custom_r,
    input  wire [7:0]            custom_g,
    input  wire [7:0]            custom_b,
    input  wire [7:0]            brightness,
    input  wire [7:0]            speed,
    input  wire                  direction,
    input  wire                  play_en,
    input  wire [7:0]            music_level,
    input  wire                  auto_en,
    input  wire [LED_NUM*24-1:0] ext_rgb,

    output reg  [LED_NUM*24-1:0] led_grb
);

    wire [1:0] spd = speed[7:6];
    reg [31:0] flow_max;
    reg [31:0] breath_max;
    reg [31:0] rainbow_max;
    reg [31:0] blink_max;
    reg [31:0] slow_max;
    reg [31:0] auto_max;

    always @(*) begin
        flow_max    = 32'd6_000_000;
        breath_max  = 32'd120_000;
        rainbow_max = 32'd300_000;
        blink_max   = 32'd8_000_000;
        case (spd)
            2'd0: begin
                flow_max    = 32'd12_000_000;
                breath_max  = 32'd200_000;
                rainbow_max = 32'd600_000;
                blink_max   = 32'd16_000_000;
            end
            2'd1: begin
                flow_max    = 32'd6_000_000;
                breath_max  = 32'd120_000;
                rainbow_max = 32'd300_000;
                blink_max   = 32'd8_000_000;
            end
            2'd2: begin
                flow_max    = 32'd2_500_000;
                breath_max  = 32'd60_000;
                rainbow_max = 32'd150_000;
                blink_max   = 32'd4_000_000;
            end
            2'd3: begin
                flow_max    = 32'd1_000_000;
                breath_max  = 32'd30_000;
                rainbow_max = 32'd80_000;
                blink_max   = 32'd2_000_000;
            end
            default: ;
        endcase
        slow_max = blink_max << 2;
        auto_max = 32'd150_000_000;
    end

    reg [31:0] flow_cnt;
    reg [31:0] breath_cnt;
    reg [31:0] rainbow_cnt;
    reg [31:0] blink_cnt;
    reg [31:0] slow_cnt;
    reg [31:0] auto_cnt;
    reg [2:0]  flow_pos;
    reg [2:0]  ping_pos;
    reg        ping_dir;
    reg [7:0]  breath_value;
    reg        breath_dir;
    reg [7:0]  rainbow_phase;
    reg        blink_flag;
    reg        slow_flag;
    reg [4:0]  auto_idx;
    reg [15:0] lfsr;
    reg [LED_NUM*24-1:0] rainbow_rgb;

    integer i;
    integer j;
    reg [23:0] base_rgb;
    reg [23:0] temp_rgb;
    reg [23:0] pcol;
    reg [7:0]  base_r;
    reg [7:0]  base_g;
    reg [7:0]  base_b;
    reg [7:0]  r;
    reg [7:0]  g;
    reg [7:0]  b;
    reg [7:0]  rr;
    reg [7:0]  gg;
    reg [7:0]  bb;
    reg [7:0]  bright_eff;
    reg [2:0]  disp_pos;
    reg [4:0]  eff_mode;

    function [23:0] rgb_to_grb;
        input [7:0] ir;
        input [7:0] ig;
        input [7:0] ib;
        begin
            rgb_to_grb = {ig, ir, ib};
        end
    endfunction

    function [7:0] scale8;
        input [7:0] x;
        input [7:0] s;
        reg [15:0] m;
        begin
            m = 16'd0;
            if (s == 8'hFF) begin
                scale8 = x;
            end else begin
                m = x * s;
                scale8 = m[15:8];
            end
        end
    endfunction

    function [23:0] color_table;
        input [4:0] sel;
        begin
            case (sel)
                5'd0:  color_table = {8'hFF,8'h00,8'h00};
                5'd1:  color_table = {8'h00,8'hFF,8'h00};
                5'd2:  color_table = {8'h00,8'h00,8'hFF};
                5'd3:  color_table = {8'hFF,8'hFF,8'hFF};
                5'd4:  color_table = {8'hFF,8'h20,8'h80};
                5'd5:  color_table = {8'hFF,8'hC0,8'h00};
                5'd6:  color_table = {8'h00,8'hFF,8'hFF};
                5'd7:  color_table = {8'h80,8'h00,8'hFF};
                5'd8:  color_table = {8'hFF,8'h40,8'h00};
                5'd9:  color_table = {8'hFF,8'hB0,8'h60};
                5'd10: color_table = {8'h40,8'hA0,8'hFF};
                5'd11: color_table = {8'h80,8'hFF,8'h00};
                5'd12: color_table = {8'hFF,8'h10,8'h40};
                5'd13: color_table = {8'h00,8'h80,8'hFF};
                5'd14: color_table = {8'hFF,8'hD0,8'h00};
                5'd15: color_table = {8'hA0,8'h60,8'hFF};
                default: color_table = {8'hFF,8'h00,8'h00};
            endcase
        end
    endfunction

    function [23:0] wheel;
        input [7:0] pos;
        reg [7:0] p;
        reg [7:0] wr;
        reg [7:0] wg;
        reg [7:0] wb;
        reg [9:0] mul3;
        begin
            p = 8'd0;
            wr = 8'd0;
            wg = 8'd0;
            wb = 8'd0;
            mul3 = 10'd0;
            if (pos < 8'd85) begin
                mul3 = {2'd0, pos} + ({1'd0, pos, 1'b0});
                wr = 8'hFF - mul3[7:0];
                wg = mul3[7:0];
                wb = 8'h00;
            end else if (pos < 8'd170) begin
                p = pos - 8'd85;
                mul3 = {2'd0, p} + ({1'd0, p, 1'b0});
                wr = 8'h00;
                wg = 8'hFF - mul3[7:0];
                wb = mul3[7:0];
            end else begin
                p = pos - 8'd170;
                mul3 = {2'd0, p} + ({1'd0, p, 1'b0});
                wr = mul3[7:0];
                wg = 8'h00;
                wb = 8'hFF - mul3[7:0];
            end
            wheel = {wr, wg, wb};
        end
    endfunction

    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) begin
            flow_cnt      <= 32'd0;
            breath_cnt    <= 32'd0;
            rainbow_cnt   <= 32'd0;
            blink_cnt     <= 32'd0;
            slow_cnt      <= 32'd0;
            auto_cnt      <= 32'd0;
            flow_pos      <= 3'd0;
            ping_pos      <= 3'd0;
            ping_dir      <= 1'b1;
            breath_value  <= 8'd0;
            breath_dir    <= 1'b1;
            rainbow_phase <= 8'd0;
            blink_flag    <= 1'b1;
            slow_flag     <= 1'b1;
            auto_idx      <= 5'd1;
            lfsr          <= 16'hACE1;
            rainbow_rgb   <= {LED_NUM*24{1'b0}};
        end else if (play_en) begin
            for (j = 0; j < LED_NUM; j = j + 1) begin
                rainbow_rgb[j*24 +: 24] <= wheel(rainbow_phase + j * 8'd32);
            end

            if (flow_cnt < flow_max - 1'b1) begin
                flow_cnt <= flow_cnt + 1'b1;
            end else begin
                flow_cnt <= 32'd0;
                flow_pos <= flow_pos + 1'b1;
                if (ping_dir) begin
                    if (ping_pos == 3'd7) begin
                        ping_dir <= 1'b0;
                        ping_pos <= 3'd6;
                    end else begin
                        ping_pos <= ping_pos + 1'b1;
                    end
                end else begin
                    if (ping_pos == 3'd0) begin
                        ping_dir <= 1'b1;
                        ping_pos <= 3'd1;
                    end else begin
                        ping_pos <= ping_pos - 1'b1;
                    end
                end
                lfsr <= {lfsr[14:0], lfsr[15]^lfsr[13]^lfsr[12]^lfsr[10]};
            end

            if (breath_cnt < breath_max - 1'b1) begin
                breath_cnt <= breath_cnt + 1'b1;
            end else begin
                breath_cnt <= 32'd0;
                if (breath_dir) begin
                    if (breath_value == 8'hFF) begin
                        breath_dir   <= 1'b0;
                        breath_value <= 8'hFE;
                    end else begin
                        breath_value <= breath_value + 1'b1;
                    end
                end else begin
                    if (breath_value == 8'h00) begin
                        breath_dir   <= 1'b1;
                        breath_value <= 8'h01;
                    end else begin
                        breath_value <= breath_value - 1'b1;
                    end
                end
            end

            if (rainbow_cnt < rainbow_max - 1'b1) begin
                rainbow_cnt <= rainbow_cnt + 1'b1;
            end else begin
                rainbow_cnt   <= 32'd0;
                rainbow_phase <= rainbow_phase + 1'b1;
            end

            if (blink_cnt < blink_max - 1'b1) begin
                blink_cnt <= blink_cnt + 1'b1;
            end else begin
                blink_cnt  <= 32'd0;
                blink_flag <= ~blink_flag;
            end

            if (slow_cnt < slow_max - 1'b1) begin
                slow_cnt <= slow_cnt + 1'b1;
            end else begin
                slow_cnt  <= 32'd0;
                slow_flag <= ~slow_flag;
            end

            if (auto_cnt < auto_max - 1'b1) begin
                auto_cnt <= auto_cnt + 1'b1;
            end else begin
                auto_cnt <= 32'd0;
                if (auto_idx >= 5'd16) auto_idx <= 5'd1;
                else                   auto_idx <= auto_idx + 1'b1;
            end
        end
    end

    always @(*) begin
        led_grb = {LED_NUM*24{1'b0}};
        i = 0;
        base_rgb = 24'd0;
        temp_rgb = 24'd0;
        pcol = 24'd0;
        base_r = 8'd0;
        base_g = 8'd0;
        base_b = 8'd0;
        r = 8'd0;
        g = 8'd0;
        b = 8'd0;
        rr = 8'd0;
        gg = 8'd0;
        bb = 8'd0;
        bright_eff = 8'd0;
        disp_pos = 3'd0;
        eff_mode = 5'd0;

        if (color_sel == 5'd16) base_rgb = {custom_r, custom_g, custom_b};
        else                    base_rgb = color_table(color_sel);
        base_r = base_rgb[23:16];
        base_g = base_rgb[15:8];
        base_b = base_rgb[7:0];

        if (music_level != 8'd0) bright_eff = scale8(brightness, music_level);
        else                     bright_eff = brightness;

        if ((mode == 5'd17) || auto_en) eff_mode = auto_idx;
        else                            eff_mode = mode;

        case (eff_mode)
            5'd0: begin
                led_grb = {LED_NUM*24{1'b0}};
            end

            5'd1: begin
                r = scale8(base_r, bright_eff);
                g = scale8(base_g, bright_eff);
                b = scale8(base_b, bright_eff);
                for (i = 0; i < LED_NUM; i = i + 1) led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
            end

            5'd2: begin
                r = scale8(8'hFF, bright_eff);
                for (i = 0; i < LED_NUM; i = i + 1) led_grb[i*24 +: 24] = rgb_to_grb(r, r, r);
            end

            5'd3: begin
                rr = scale8(scale8(base_r, breath_value), bright_eff);
                gg = scale8(scale8(base_g, breath_value), bright_eff);
                bb = scale8(scale8(base_b, breath_value), bright_eff);
                for (i = 0; i < LED_NUM; i = i + 1) led_grb[i*24 +: 24] = rgb_to_grb(rr, gg, bb);
            end

            5'd4: begin
                if (blink_flag) begin
                    r = scale8(base_r, bright_eff);
                    g = scale8(base_g, bright_eff);
                    b = scale8(base_b, bright_eff);
                end
                for (i = 0; i < LED_NUM; i = i + 1) led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
            end

            5'd5: begin
                if (slow_flag) begin
                    r = scale8(base_r, bright_eff);
                    g = scale8(base_g, bright_eff);
                    b = scale8(base_b, bright_eff);
                end
                for (i = 0; i < LED_NUM; i = i + 1) led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
            end

            5'd6: begin
                disp_pos = direction ? (3'd7 - flow_pos) : flow_pos;
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[2:0] == disp_pos) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd7: begin
                disp_pos = direction ? (3'd7 - flow_pos) : flow_pos;
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[2:0] == disp_pos) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else if (i[2:0] == (disp_pos - 3'd1)) begin
                        r = scale8(scale8(base_r, 8'd100), bright_eff);
                        g = scale8(scale8(base_g, 8'd100), bright_eff);
                        b = scale8(scale8(base_b, 8'd100), bright_eff);
                    end else if (i[2:0] == (disp_pos - 3'd2)) begin
                        r = scale8(scale8(base_r, 8'd35), bright_eff);
                        g = scale8(scale8(base_g, 8'd35), bright_eff);
                        b = scale8(scale8(base_b, 8'd35), bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd8: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[2:0] == ping_pos) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd9: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[2:0] <= flow_pos) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd10: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[0] == blink_flag) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd11: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (i[2:0] <= brightness[7:5]) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd12: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    temp_rgb = wheel(i * 8'd32);
                    rr = scale8(temp_rgb[23:16], bright_eff);
                    gg = scale8(temp_rgb[15:8],  bright_eff);
                    bb = scale8(temp_rgb[7:0],   bright_eff);
                    led_grb[i*24 +: 24] = rgb_to_grb(rr, gg, bb);
                end
            end

            5'd13: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    temp_rgb = rainbow_rgb[i*24 +: 24];
                    rr = scale8(temp_rgb[23:16], bright_eff);
                    gg = scale8(temp_rgb[15:8],  bright_eff);
                    bb = scale8(temp_rgb[7:0],   bright_eff);
                    led_grb[i*24 +: 24] = rgb_to_grb(rr, gg, bb);
                end
            end

            5'd14: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    temp_rgb = rainbow_rgb[i*24 +: 24];
                    rr = scale8(scale8(temp_rgb[23:16], breath_value), bright_eff);
                    gg = scale8(scale8(temp_rgb[15:8],  breath_value), bright_eff);
                    bb = scale8(scale8(temp_rgb[7:0],   breath_value), bright_eff);
                    led_grb[i*24 +: 24] = rgb_to_grb(rr, gg, bb);
                end
            end

            5'd15: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    if (lfsr[i]) begin
                        r = scale8(base_r, bright_eff);
                        g = scale8(base_g, bright_eff);
                        b = scale8(base_b, bright_eff);
                    end else begin
                        r = 8'd0;
                        g = 8'd0;
                        b = 8'd0;
                    end
                    led_grb[i*24 +: 24] = rgb_to_grb(r, g, b);
                end
            end

            5'd16: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    rr = scale8(8'hFF, bright_eff);
                    gg = scale8({lfsr[i +: 3], 5'h00}, bright_eff);
                    led_grb[i*24 +: 24] = rgb_to_grb(rr, gg, 8'h00);
                end
            end

            5'd19: begin
                for (i = 0; i < LED_NUM; i = i + 1) begin
                    pcol = ext_rgb[i*24 +: 24];
                    led_grb[i*24 +: 24] = rgb_to_grb(pcol[7:0], pcol[15:8], pcol[23:16]);
                end
            end

            default: begin
                led_grb = {LED_NUM*24{1'b0}};
            end
        endcase
    end

endmodule
