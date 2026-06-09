// ============================================================
// param_regs.v
// Runtime parameter registers for the BLE command protocol.
//
// Command ownership:
//   C_MODE / C_SCENE / C_CLEAR change the effect mode.
//   C_COLOR / C_RGB only change color parameters.
//   AA 12 RGB pixel frames only update the external pixel buffer.
// ============================================================
module param_regs (
    input  wire         clk,
    input  wire         rst_n,

    input  wire [7:0]   cmd,
    input  wire [7:0]   d1,
    input  wire [7:0]   d2,
    input  wire [7:0]   d3,
    input  wire         frame_valid,

    input  wire [191:0] rgb_data,
    input  wire         rgb_valid,
    output reg  [191:0] ext_rgb,

    output reg  [4:0]   mode,
    output reg  [4:0]   color_sel,
    output reg  [7:0]   custom_r,
    output reg  [7:0]   custom_g,
    output reg  [7:0]   custom_b,
    output reg  [7:0]   brightness,
    output reg  [7:0]   speed,
    output reg          direction,
    output reg          play_en,
    output reg          clear_en,
    output reg  [7:0]   music_level,
    output reg  [7:0]   sensor_x,
    output reg  [7:0]   sensor_y,
    output reg          auto_en,
    output reg          cmd_valid
);

    localparam [7:0] C_MODE   = 8'h01;
    localparam [7:0] C_COLOR  = 8'h02;
    localparam [7:0] C_RGB    = 8'h03;
    localparam [7:0] C_BRIGHT = 8'h04;
    localparam [7:0] C_SPEED  = 8'h05;
    localparam [7:0] C_DIR    = 8'h06;
    localparam [7:0] C_PLAY   = 8'h07;
    localparam [7:0] C_CLEAR  = 8'h08;
    localparam [7:0] C_MUSIC  = 8'h09;
    localparam [7:0] C_SENSOR = 8'h0A;
    localparam [7:0] C_SCENE  = 8'h0B;
    localparam [7:0] C_AUTO   = 8'h0C;
    localparam [7:0] C_RESET  = 8'h0D;

    task set_defaults;
        begin
            mode        <= 5'd1;
            color_sel   <= 5'd0;
            custom_r    <= 8'hFF;
            custom_g    <= 8'h00;
            custom_b    <= 8'h00;
            brightness  <= 8'd96;
            speed       <= 8'd128;
            direction   <= 1'b0;
            play_en     <= 1'b1;
            clear_en    <= 1'b0;
            music_level <= 8'd0;
            sensor_x    <= 8'd128;
            sensor_y    <= 8'd128;
            auto_en     <= 1'b0;
        end
    endtask

    always @(posedge clk or negedge rst_n) begin
        if (!rst_n) begin
            set_defaults;
            cmd_valid <= 1'b0;
            ext_rgb   <= 192'd0;
        end else begin
            cmd_valid <= 1'b0;
            clear_en  <= 1'b0;

            if (rgb_valid) begin
                ext_rgb <= rgb_data;
            end

            if (frame_valid) begin
                cmd_valid <= 1'b1;
                case (cmd)
                    C_MODE: begin
                        mode    <= d1[4:0];
                        auto_en <= (d1[4:0] == 5'd17);
                    end

                    C_COLOR: color_sel <= d1[4:0];

                    C_RGB: begin
                        custom_r  <= d1;
                        custom_g  <= d2;
                        custom_b  <= d3;
                        color_sel <= 5'd16;
                    end

                    C_BRIGHT: brightness <= d1;
                    C_SPEED:  speed      <= d1;
                    C_DIR:    direction  <= d1[0];
                    C_PLAY:   play_en    <= d1[0];

                    C_CLEAR: begin
                        clear_en <= 1'b1;
                        mode     <= 5'd0;
                        auto_en  <= 1'b0;
                        ext_rgb  <= 192'd0;
                    end

                    C_MUSIC: music_level <= d1;

                    C_SENSOR: begin
                        sensor_x <= d1;
                        sensor_y <= d2;
                    end

                    C_SCENE: begin
                        case (d1)
                            8'd0: begin
                                mode <= 5'd3;  color_sel <= 5'd9;
                                brightness <= 8'd40;  speed <= 8'd60;
                                play_en <= 1'b1; auto_en <= 1'b0;
                            end
                            8'd1: begin
                                mode <= 5'd2;  color_sel <= 5'd3;
                                brightness <= 8'd128; speed <= 8'd128;
                                play_en <= 1'b1; auto_en <= 1'b0;
                            end
                            8'd2: begin
                                mode <= 5'd13;
                                brightness <= 8'd160; speed <= 8'd220;
                                play_en <= 1'b1; auto_en <= 1'b0;
                            end
                            8'd3: begin
                                mode <= 5'd4;
                                brightness <= 8'd200; speed <= 8'd200;
                                play_en <= 1'b1; auto_en <= 1'b0;
                            end
                            8'd4: begin
                                mode <= 5'd3; color_sel <= 5'd4;
                                brightness <= 8'd90; speed <= 8'd80;
                                play_en <= 1'b1; auto_en <= 1'b0;
                            end
                            8'd5: begin
                                mode <= 5'd17;
                                brightness <= 8'd128; speed <= 8'd150;
                                play_en <= 1'b1; auto_en <= 1'b1;
                            end
                            default: ;
                        endcase
                    end

                    C_AUTO: auto_en <= d1[0];

                    C_RESET: begin
                        set_defaults;
                        ext_rgb <= 192'd0;
                    end

                    default: ;
                endcase
            end
        end
    end

endmodule
